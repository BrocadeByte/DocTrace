package com.doctrace.rag.metrics.model.dto;

import com.doctrace.rag.common.exception.BusinessException;
import com.doctrace.rag.metrics.model.enums.StatsPeriod;
import jakarta.validation.constraints.*;
import lombok.Data;
import org.springframework.format.annotation.DateTimeFormat;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** 按服务端自然日查询，包含起止两天。 */
@Data
public class CallLogQuery {
    @Size(max = 128) private String keyword;
    @Positive private Long userId;
    @Positive private Long requestId;
    @Size(max = 256) private String model;
    @Pattern(regexp = "ASSISTANT|QA") private String module;
    @Pattern(regexp = "CHAT|TOOL|SUMMARY") private String kind;
    @Pattern(regexp = "OK|ERROR|CANCELLED") private String status;
    @Positive private int page = 1;
    @Min(1) @Max(100) private int size = 20;
    @NotNull private StatsPeriod period = StatsPeriod.LAST_7_DAYS;
    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) private LocalDate from;
    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) private LocalDate to;

    public void normalize() {
        if (from == null && to == null) {
            from = period.getStartTime().toLocalDate();
            to = LocalDate.now();
        } else if (from == null || to == null || from.isAfter(to) || to.getYear() > 9999 || from.getYear() < 1) {
            throw new BusinessException("请选择有效的起止日期");
        }
        if (keyword != null) keyword = keyword.strip();
    }

    public LocalDateTime getStart() { return from.atStartOfDay(); }
    public LocalDateTime getEnd() { return to.plusDays(1).atStartOfDay(); }
    public long getOffset() { return (page - 1L) * size; }
}
