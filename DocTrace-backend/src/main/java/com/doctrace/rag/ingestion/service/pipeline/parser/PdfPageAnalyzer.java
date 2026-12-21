package com.doctrace.rag.ingestion.service.pipeline.parser;

import org.apache.pdfbox.contentstream.PDFGraphicsStreamEngine;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.graphics.image.PDImage;
import org.apache.pdfbox.text.TextPosition;

import java.awt.geom.Point2D;
import java.util.*;

/** 只判断页面复杂度。表格单元格、矢量图的语义交给整页视觉解析。 */
final class PdfPageAnalyzer extends PDFGraphicsStreamEngine {
    enum Kind { BLANK, TEXT, SCANNED, TABLE, MIXED, COMPLEX }

    private final double area;
    private Point2D point;
    private Point2D origin;
    private int horizontal, vertical, rectangles, curves, segments;
    private int pendingHorizontal, pendingVertical, pendingRectangles, pendingCurves, pendingSegments;
    private double largestImage;
    private double imageArea;

    PdfPageAnalyzer(PDPage page) {
        super(page);
        var box = page.getCropBox();
        area = Math.max(1, (double) box.getWidth() * box.getHeight());
    }

    Kind classify(String text, boolean columns) {
        int length = text.strip().length();
        if (length < 50 && imageArea >= 0.8) return Kind.SCANNED;
        if (columns || (horizontal >= 3 && vertical >= 2) || rectangles >= 4) return Kind.TABLE;
        // 忽略正文中的小图标、页眉 Logo；只有图片且无文字的页面仍交给模型。
        if (largestImage >= 0.015 || imageArea >= 0.04 || (length == 0 && imageArea > 0)) return Kind.MIXED;
        if (curves >= 4 || segments >= 10 || (length == 0 && segments + curves + rectangles > 0)) {
            return Kind.COMPLEX;
        }
        return length == 0 ? Kind.BLANK : Kind.TEXT;
    }

    @Override
    public void drawImage(PDImage image) {
        // 图片在页面上的面积由变换矩阵决定，原始像素尺寸不能反映实际占比。
        double fraction = Math.abs(getGraphicsState().getCurrentTransformationMatrix()
                .createAffineTransform().getDeterminant()) / area;
        largestImage = Math.max(largestImage, fraction);
        imageArea += fraction;
    }

    /** 用跨行重复的列起点识别无边框表格，字号和坐标允许少量误差。 */
    static boolean hasAlignedColumns(List<TextPosition> positions) {
        Map<Integer, List<TextPosition>> rows = new TreeMap<>();
        for (var glyph : positions) {
            if (glyph.getUnicode() == null || glyph.getUnicode().isBlank()) continue;
            rows.computeIfAbsent(Math.round(glyph.getYDirAdj() / 3), k -> new ArrayList<>()).add(glyph);
        }
        Map<Integer, Integer> aligned = new HashMap<>();
        for (var row : rows.values()) {
            row.sort(Comparator.comparingDouble(TextPosition::getXDirAdj));
            float end = Float.NaN;
            Set<Integer> columns = new HashSet<>();
            for (var glyph : row) {
                float x = glyph.getXDirAdj();
                if (x - end > Math.max(12, 2 * glyph.getWidthOfSpace())) {
                    columns.add(Math.round(x / 6));
                }
                end = x + glyph.getWidthDirAdj();
            }
            for (int column : columns) {
                if (aligned.merge(column, 1, Integer::sum) >= 3) return true;
            }
        }
        return false;
    }

    @Override public void appendRectangle(Point2D a, Point2D b, Point2D c, Point2D d) {
        point = origin = a;
        if (a.distance(b) > 4 && b.distance(c) > 4) pendingRectangles++;
    }
    @Override public void moveTo(float x, float y) { point = origin = new Point2D.Float(x, y); }
    @Override public void lineTo(float x, float y) {
        if (point != null && point.distance(x, y) > 5) {
            pendingSegments++;
            if (Math.abs(point.getY() - y) < 1) pendingHorizontal++;
            if (Math.abs(point.getX() - x) < 1) pendingVertical++;
        }
        point = new Point2D.Float(x, y);
    }
    @Override public void curveTo(float x1, float y1, float x2, float y2, float x3, float y3) {
        point = new Point2D.Float(x3, y3);
        pendingCurves++;
    }
    @Override public Point2D getCurrentPoint() { return point; }
    @Override public void closePath() { point = origin; }
    @Override public void clip(int rule) { }
    @Override public void shadingFill(org.apache.pdfbox.cos.COSName name) { }
    @Override public void endPath() {
        point = origin = null;
        pendingHorizontal = pendingVertical = pendingRectangles = pendingCurves = pendingSegments = 0;
    }

    // 裁剪路径可能也是矩形，只统计真正绘制的路径。
    @Override public void strokePath() {
        horizontal += pendingHorizontal;
        vertical += pendingVertical;
        rectangles += pendingRectangles;
        curves += pendingCurves;
        segments += pendingSegments;
        endPath();
    }
    @Override public void fillPath(int rule) { strokePath(); }
    @Override public void fillAndStrokePath(int rule) { strokePath(); }
}
