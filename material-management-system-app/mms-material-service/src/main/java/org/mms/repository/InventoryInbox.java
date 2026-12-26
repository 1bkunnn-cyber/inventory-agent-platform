package org.mms.repository;

import lombok.RequiredArgsConstructor;
import org.mms.pojo.entity.User;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.springframework.http.HttpStatus.BAD_REQUEST;

/** A live projection of the shared inventory module, separate from tenant-scoped Flow orders. */
@Repository
@RequiredArgsConstructor
public class InventoryInbox {
    private final NamedParameterJdbcTemplate jdbc;
    private static final int SIZE = 20;

    public record Item(String kind, long id, String title, String status, LocalDateTime time,
                       String materialName, int quantity) {}
    public record Page(List<Item> items, long total) {}

    // Only these static definitions contribute identifiers to SQL. Bind all user-supplied values.
    private record Source(String kind, String table, String owner, String timestamp, String pending) {
        String from(boolean manager) {
            String filter = manager
                    ? " <> :viewer AND status IN " + pending
                    : " = :viewer AND status IN ('通过','未通过','拒绝','APPROVED','REJECTED')";
            // The issue created by application approval is a ledger side effect, not a second review.
            return " FROM " + table + " WHERE " + owner + filter
                    + (kind.equals("outbound") ? " AND application_id IS NULL" : "");
        }

        String branch(boolean manager) {
            return "(SELECT '" + kind + "' AS kind, id, status, material_id, quantity, "
                    + timestamp + " AS event_at" + from(manager)
                    + " ORDER BY event_at DESC, id DESC LIMIT :take)";
        }
    }

    private static final List<Source> SOURCES = List.of(
            new Source("application", "material_applications", "applicant_id",
                    "COALESCE(review_time, create_time)", "('待审核')"),
            new Source("inbound", "stock_ins", "operator_id", "inbound_time", "('待审核','PENDING')"),
            new Source("outbound", "stock_outs", "operator_id", "outbound_time", "('待审核','PENDING')"));

    @Transactional(readOnly = true)
    public Page page(User viewer, int page) {
        if (page < 1) throw new ResponseStatusException(BAD_REQUEST, "页码必须为正");
        boolean manager = "MANAGER".equals(viewer.getRole());
        long offset = (page - 1L) * SIZE;
        var params = Map.of("viewer", viewer.getId(), "offset", offset, "size", SIZE, "take", offset + SIZE);
        String count = SOURCES.stream().map(s -> "(SELECT COUNT(*)" + s.from(manager) + ")")
                .collect(Collectors.joining(" + ", "SELECT ", ""));
        long total = jdbc.queryForObject(count, params, Long.class);
        if (offset >= total) return new Page(List.of(), total);

        // No source can contribute more than the first offset + SIZE rows to this page.
        String union = SOURCES.stream().map(s -> s.branch(manager)).collect(Collectors.joining(" UNION ALL "));
        String sql = """
                SELECT d.kind, d.id, d.status, d.event_at, m.name AS material_name, d.quantity
                FROM (%s) d LEFT JOIN materials m ON m.id = d.material_id
                ORDER BY d.event_at DESC, d.kind, d.id DESC LIMIT :size OFFSET :offset
                """.formatted(union);
        return new Page(jdbc.query(sql, params, (rs, i) -> {
            String kind = rs.getString("kind");
            long id = rs.getLong("id");
            String label = switch (kind) {
                case "application" -> "领用申请";
                case "inbound" -> "入库单";
                case "outbound" -> "出库单";
                default -> throw new IllegalStateException("未知单据类型");
            };
            return new Item(kind, id, label + " #" + id, rs.getString("status"),
                    rs.getObject("event_at", LocalDateTime.class), rs.getString("material_name"), rs.getInt("quantity"));
        }), total);
    }
}
