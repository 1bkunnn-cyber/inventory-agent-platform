package org.mms.controller;

import lombok.RequiredArgsConstructor;
import org.mms.exception.BusinessException;
import org.mms.pojo.util.ResponseMessage;
import org.mms.security.CurrentUser;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

import static org.springframework.http.HttpStatus.BAD_REQUEST;

@RestController
@RequestMapping("/api/materials")
@RequiredArgsConstructor
public class InventoryReportController {
    private final CurrentUser user;
    private final JdbcTemplate jdbc;

    public record Entry(long id, long materialId, String name, long warehouseId, String sourceType,
                        long sourceId, int delta, long actorId, LocalDateTime createdAt) {}

    public record Balance(long id, String name, long actual, long expected, long opening, long delta) {}

    public record Coverage(long id, String name, long warehouseId, String warehouseName,
                           String materialNumber, long quantity, long total, int group) {}
    public record DailyIssue(String date, long quantity) {}
    public record Analysis(long[] counts, List<Coverage> records, List<DailyIssue> trend, String asOf) {}

    @GetMapping("/analysis")
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ResponseMessage<Analysis> analysis(@RequestParam(value = "warehouseId", required = false) Long warehouseId,
                                              @RequestParam(value = "keyword", defaultValue = "") String keyword,
                                              @RequestParam(value = "risk", defaultValue = "0") int risk,
                                              @RequestParam(value = "page", defaultValue = "1") int page) {
        var viewer = user.user();
        boolean global = "MANAGER".equals(viewer.getRole());
        user.check(global || "ADMIN".equals(viewer.getRole()));
        if (page < 1 || risk < 0 || risk > 5 || keyword.length() > 100 || (warehouseId != null && warehouseId < 1))
            throw new ResponseStatusException(BAD_REQUEST, "请检查仓库、风险、页码或关键词长度");

        // The operator predicate belongs in ON: stock with no visible issues must still be counted.
        LocalDateTime end = LocalDateTime.now();
        LocalDateTime start = end.minusDays(30);
        List<Object> args = new ArrayList<>(List.of(start, end));
        String scope = """
                materials m LEFT JOIN stock_outs d ON d.material_id = m.id
                  AND d.outbound_time BETWEEN ? AND ? AND d.status IN ('通过', 'APPROVED')
                """;
        if (!global) {
            scope += " AND d.operator_id = ?";
            args.add(viewer.getId());
        }
        scope += " WHERE 1=1";
        if (warehouseId != null) {
            scope += " AND m.warehouse_id = ?";
            args.add(warehouseId);
        }
        if (!keyword.isBlank()) {
            String pattern = "%" + keyword.trim().replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
            scope += " AND (LOWER(m.name) LIKE LOWER(?) ESCAPE '!' OR LOWER(m.material_number) LIKE LOWER(?) ESCAPE '!')";
            args.add(pattern);
            args.add(pattern);
        }

        // Compare exact ratios before rounding. Sort narrow rows before joining display fields.
        String ranked = """
                SELECT id, quantity, total,
                    CASE WHEN quantity <= 0 THEN 1 WHEN total = 0 THEN 5
                         WHEN quantity * 30.0 <= total * 3 THEN 1
                         WHEN quantity * 30.0 <= total * 7 THEN 2
                         WHEN quantity <= total THEN 3 ELSE 4 END AS bucket
                FROM (SELECT m.id, m.quantity, COALESCE(SUM(d.quantity), 0) AS total FROM
                """ + scope + " GROUP BY m.id, m.quantity) totals";
        long[] counts = new long[6];
        jdbc.query("SELECT bucket, COUNT(*) FROM (" + ranked + ") ranked GROUP BY bucket", rs -> {
            counts[rs.getInt(1)] = rs.getLong(2);
            counts[0] += rs.getLong(2);
        }, args.toArray());
        long offset = (page - 1L) * 20;
        List<Coverage> records = List.of();
        if (offset < counts[risk]) {
            var pageArgs = new ArrayList<>(args);
            String filter = "";
            if (risk != 0) {
                filter = " WHERE bucket = ?";
                pageArgs.add(risk);
            }
            pageArgs.add(offset);
            String sql = "SELECT m.id, m.name, m.warehouse_id, w.name, m.material_number, r.quantity, r.total, r.bucket"
                    + " FROM (SELECT *, CASE WHEN quantity <= 0 THEN 0 ELSE quantity * 30.000000 / NULLIF(total, 0) END AS days_left"
                    + " FROM (" + ranked + ") ranked" + filter + """
                     ORDER BY bucket, days_left, id LIMIT 20 OFFSET ?) r
                    JOIN materials m ON m.id = r.id LEFT JOIN warehouses w ON w.id = m.warehouse_id
                    ORDER BY r.bucket, r.days_left, r.id
                    """;
            records = jdbc.query(sql, (rs, i) -> new Coverage(rs.getLong(1), rs.getString(2), rs.getLong(3),
                    rs.getString(4), rs.getString(5), rs.getLong(6), rs.getLong(7), rs.getInt(8)), pageArgs.toArray());
        }

        var daily = new HashMap<LocalDate, Long>();
        jdbc.query("SELECT CAST(d.outbound_time AS DATE), SUM(d.quantity) FROM " + scope
                + " AND d.outbound_time IS NOT NULL GROUP BY CAST(d.outbound_time AS DATE)", rs -> {
            daily.put(rs.getDate(1).toLocalDate(), rs.getLong(2));
        }, args.toArray());
        var trend = start.toLocalDate().datesUntil(end.toLocalDate().plusDays(1))
                .map(day -> new DailyIssue(day.toString(), daily.getOrDefault(day, 0L))).toList();
        return ResponseMessage.success(new Analysis(counts, records, trend, end.toString()));
    }

    @GetMapping("/ledger")
    public ResponseMessage<List<Entry>> ledger(@RequestParam(value = "materialId", required = false) Long materialId,
                                               @RequestParam(value = "page", defaultValue = "1") int page,
                                               @RequestParam(value = "size", defaultValue = "20") int size) {
        user.check(user.manager());
        if (page < 1 || size < 1 || size > 100) throw new BusinessException("页码必须为正，每页限 1 到 100 条");
        long offset = (long) (page - 1) * size;
        String sql = """
                SELECT s.id, s.material_id, m.name, s.warehouse_id, s.source_type,
                       s.source_id, s.delta, s.actor_id, s.created_at
                FROM stock_movement s LEFT JOIN materials m ON m.id = s.material_id
                """ + (materialId == null ? "" : " WHERE s.material_id = ?")
                + " ORDER BY s.id DESC LIMIT ? OFFSET ?";
        Object[] args = materialId == null ? new Object[]{size, offset} : new Object[]{materialId, size, offset};
        return ResponseMessage.success(jdbc.query(sql, (rs, row) -> new Entry(
                rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getLong(4), rs.getString(5),
                rs.getLong(6), rs.getInt(7), rs.getLong(8), rs.getTimestamp(9).toLocalDateTime()), args));
    }

    @GetMapping("/reconciliation")
    public ResponseMessage<List<Balance>> reconciliation() {
        user.check(user.manager());
        return ResponseMessage.success(jdbc.query("""
                SELECT r.id, r.name, r.actual, r.expected, COALESCE(b.quantity, 0)
                FROM stock_reconciliation r LEFT JOIN opening_balance b ON b.material_id = r.id
                ORDER BY CASE WHEN r.actual <> r.expected THEN 0 ELSE 1 END, r.id
                """, (rs, row) -> new Balance(rs.getLong(1), rs.getString(2), rs.getLong(3),
                rs.getLong(4), rs.getLong(5), rs.getLong(4) - rs.getLong(5))));
    }
}
