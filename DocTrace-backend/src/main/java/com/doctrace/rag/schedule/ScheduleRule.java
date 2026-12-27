package com.doctrace.rag.schedule;

import com.doctrace.rag.common.exception.BusinessException;
import org.springframework.ai.tool.annotation.ToolParam;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.List;

/** 日历规则按当地时间计算，固定间隔以已存的计划时间为锚点。 */
public record ScheduleRule(Type type, String timezone,
                           @ToolParam(required=false) String time, @ToolParam(required=false) String date,
                           @ToolParam(required=false) List<Integer> weekdays,
                           @ToolParam(required=false) Integer monthDay, @ToolParam(required=false) Integer minutes) {
    public enum Type { ONCE, DAILY, WEEKLY, MONTHLY, INTERVAL }

    // 停机后只记录最近一期，固定间隔和日历规则都沿用原计划时区。
    Instant latest(Instant first, Instant next) {
        if (next == null) return first;
        if (type == Type.INTERVAL) return next.minus(minutes, ChronoUnit.MINUTES);
        ZoneId zone = ZoneId.of(timezone);
        var date = next.atZone(zone).toLocalDate().minusDays(1);
        var at = LocalTime.parse(time);
        while (date.isAfter(first.atZone(zone).toLocalDate())) {
            if (matches(date)) return date.atTime(at).atZone(zone).toInstant();
            date = date.minusDays(1);
        }
        return first;
    }

    private boolean matches(LocalDate day) {
        return switch (type) {
            case WEEKLY -> weekdays.contains(day.getDayOfWeek().getValue());
            case MONTHLY -> day.getDayOfMonth() == monthDay;
            default -> true;
        };
    }

    public Instant next(Instant now, Instant previous) {
        if (type == null || timezone == null) throw new BusinessException("请选择执行频率和时区");
        try {
            ZoneId zone = ZoneId.of(timezone);
            if (type == Type.INTERVAL) {
                if (minutes == null || minutes < 15 || minutes > 525600)
                    throw new BusinessException("间隔须为 15 至 525600 分钟");
                Instant anchor = previous == null ? now : previous;
                long steps = Math.max(1, ChronoUnit.MINUTES.between(anchor, now) / minutes + 1);
                return anchor.plus(steps * minutes, ChronoUnit.MINUTES);
            }
            if (time == null || time.length() != 5) throw new BusinessException("请填写执行时间");
            LocalTime at = LocalTime.parse(time);
            if (type == Type.ONCE) {
                if (previous != null) return null;
                if (date == null || date.length() != 10) throw new BusinessException("请选择执行日期");
                Instant once = LocalDate.parse(date).atTime(at).atZone(zone).toInstant();
                if (!once.isAfter(now)) throw new BusinessException("单次执行时间必须晚于当前时间");
                return once;
            }
            if (type == Type.WEEKLY && (weekdays == null || weekdays.isEmpty() || weekdays.size() > 7 ||
                    weekdays.stream().anyMatch(d -> d == null || d < 1 || d > 7)))
                throw new BusinessException("请选择每周的执行日期");
            if (type == Type.MONTHLY && (monthDay == null || monthDay < 1 || monthDay > 31))
                throw new BusinessException("请选择每月的执行日");
            LocalDate day = now.atZone(zone).toLocalDate();
            for (int i = 0; i < 63; i++, day = day.plusDays(1)) {
                if (!matches(day)) continue;
                Instant candidate = day.atTime(at).atZone(zone).toInstant();
                if (candidate.isAfter(now)) return candidate;
            }
        } catch (DateTimeException e) {
            throw new BusinessException("日期、时间或时区无效");
        }
        throw new BusinessException("无法计算下次执行时间");
    }
}
