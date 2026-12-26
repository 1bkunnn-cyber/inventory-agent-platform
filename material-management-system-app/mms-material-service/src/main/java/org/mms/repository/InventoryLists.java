package org.mms.repository;

import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.Setter;
import org.mms.pojo.dto.*;
import org.mms.pojo.entity.User;
import org.springframework.jdbc.core.BeanPropertyRowMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.DateTimeException;
import java.util.List;

import static org.springframework.http.HttpStatus.BAD_REQUEST;

@Repository
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class InventoryLists {
    private final JdbcTemplate jdbc;

    @Getter @Setter
    public static class Filter {
        private int page = 1;
        private int size = 20;
        private String keyword, status, urgency;
        private Long materialId, warehouseId, typeId, documentId;
        private Boolean lowStock;
        private String issueDay, asOf;
    }

    public record Page(List<?> records, long total, int page, int size) {}

    @Getter @Setter
    public static class Item extends MaterialDto {
        private String typeName, warehouseName;
    }

    @Getter @Setter
    public static class Application extends MaterialApplicationDto {
        private String typeName, warehouseName;
    }

    @Getter @Setter
    public static class Receipt extends MaterialInboundDto {
        private String materialName, typeName, warehouseName;
    }

    @Getter @Setter
    public static class Issue extends MaterialOutboundDto {
        private String materialName, typeName, warehouseName;
    }

    private static final String NAMES = ", t.name AS type_name, w.name AS warehouse_name";
    private static final String REFERENCES = """
             LEFT JOIN material_types t ON t.id = m.material_type_id
             LEFT JOIN warehouses w ON w.id = m.warehouse_id
            """;
    private static final String MATERIAL = " LEFT JOIN materials m ON m.id = d.material_id ";
    private static final String ORDER_FIELDS = """
            d.id, d.material_id, d.quantity, d.status, d.operator_id, d.reviewer_id,
            m.name AS material_name,
            """;

    public enum View {
        ITEMS(Item.class, """
                m.id, m.name, m.material_number, m.material_type_id AS type_id, m.warehouse_id,
                m.quantity, (m.quantity <= 50) AS low_stock, m.status, m.create_time
                """ + NAMES, "materials m ", REFERENCES, null, "m.id DESC", "m.name", "m.material_number"),
        TYPES(MaterialTypeDto.class, "t.id, t.name, t.type_number, t.description, t.create_time",
                "material_types t ", "", null, "t.id DESC", "t.name", "t.type_number"),
        APPLICATIONS(Application.class, """
                d.id, d.material_id, d.quantity, d.status, d.apply_reason, d.urgency,
                d.applicant_id, d.reviewer_id, d.review_comments, d.create_time, d.review_time,
                m.name AS material_name, a.position AS applicant_name, r.position AS reviewer_name
                """ + NAMES, "material_applications d ", MATERIAL + """
                LEFT JOIN users a ON a.id = d.applicant_id
                LEFT JOIN users r ON r.id = d.reviewer_id
                """ + REFERENCES, "d.applicant_id", "d.create_time DESC, d.id DESC",
                "m.name", "m.material_number", "d.apply_reason", "a.position", "a.username"),
        INBOUND(Receipt.class, ORDER_FIELDS + "d.inbound_number, d.inbound_time, d.expiration_date" + NAMES,
                "stock_ins d ", MATERIAL + REFERENCES, "d.operator_id", "d.inbound_time DESC, d.id DESC",
                "m.name", "m.material_number", "d.inbound_number"),
        OUTBOUND(Issue.class, ORDER_FIELDS + "d.outbound_number, d.outbound_time, d.application_id" + NAMES,
                "stock_outs d ", MATERIAL + REFERENCES, "d.operator_id", "d.outbound_time DESC, d.id DESC",
                "m.name", "m.material_number", "d.outbound_number");

        final Class<?> dto;
        final String columns, table, joins, owner, order;
        final String[] search;

        View(Class<?> dto, String columns, String table, String joins, String owner, String order, String... search) {
            this.dto = dto;
            this.columns = columns;
            this.table = table;
            this.joins = joins;
            this.owner = owner;
            this.order = order;
            this.search = search;
        }
    }

    public List<?> all(View view, User viewer) {
        return run(view, viewer, new Filter(), false).records();
    }

    public Page page(View view, User viewer, Filter filter) {
        if (filter.page < 1 || filter.size < 1 || filter.size > 100)
            throw new ResponseStatusException(BAD_REQUEST, "页码必须为正，每页限 1 到 100 条");
        return run(view, viewer, filter, true);
    }

    private Page run(View view, User viewer, Filter f, boolean paged) {
        List<Object> args = new ArrayList<>();
        StringBuilder where = new StringBuilder(" WHERE 1=1");
        if (view.owner != null && !"MANAGER".equals(viewer.getRole())) {
            where.append(" AND ").append(view.owner).append(" = ?");
            args.add(viewer.getId());
        }
        if (view.owner != null) equal(where, args, "d.id", f.documentId);
        if (view != View.TYPES) {
            equal(where, args, view == View.ITEMS ? "m.status" : "d.status", f.status);
            equal(where, args, view == View.ITEMS ? "m.id" : "d.material_id", f.materialId);
            equal(where, args, "m.warehouse_id", f.warehouseId);
            equal(where, args, "m.material_type_id", f.typeId);
            if (f.lowStock != null) where.append(f.lowStock ? " AND m.quantity <= 50" : " AND m.quantity > 50");
        }
        if (view == View.APPLICATIONS) equal(where, args, "d.urgency", f.urgency);
        boolean drill = view == View.OUTBOUND && f.issueDay != null;
        if (drill) {
            // A day at either end of the reporting window is only partially covered.
            try {
                LocalDate day = LocalDate.parse(f.issueDay);
                LocalDateTime end = LocalDateTime.parse(f.asOf == null ? "" : f.asOf);
                if (day.isAfter(end.toLocalDate()) || day.isBefore(end.minusDays(30).toLocalDate()))
                    throw new DateTimeException("outside reporting window");
                where.append(" AND d.status IN ('通过','APPROVED') AND d.outbound_time BETWEEN ? AND ?")
                     .append(" AND d.outbound_time >= ? AND d.outbound_time < ? AND m.id IS NOT NULL");
                args.add(end.minusDays(30));
                args.add(end);
                args.add(day.atStartOfDay());
                args.add(day.plusDays(1).atStartOfDay());
            } catch (DateTimeException invalid) {
                throw new ResponseStatusException(BAD_REQUEST, "请重新选择分析日期");
            }
        }
        boolean search = f.keyword != null && !f.keyword.isBlank();
        if (search) {
            String pattern = "%" + f.keyword.trim().replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
            List<String> parts = new ArrayList<>();
            for (String field : drill ? new String[]{"m.name", "m.material_number"} : view.search) {
                parts.add(drill ? "LOWER(" + field + ") LIKE LOWER(?) ESCAPE '!'" : field + " LIKE ? ESCAPE '!'");
                args.add(pattern);
            }
            where.append(" AND (").append(String.join(" OR ", parts)).append(")");
        }
        String from = " FROM " + view.table;
        String order = view.order;
        if (view == View.ITEMS && Boolean.TRUE.equals(f.lowStock)) order = "m.quantity, m.id";
        if (!paged && view == View.APPLICATIONS) order = "CASE WHEN d.urgency = '紧急' THEN 0 ELSE 1 END, " + order;
        String sql = "SELECT " + view.columns + from + view.joins + where + " ORDER BY " + order;
        long total = 0;
        if (paged) {
            // All joins are to primary keys. Omit display-only joins from counts.
            boolean joinedFilter = view.owner != null && (drill || search || f.warehouseId != null || f.typeId != null || f.lowStock != null);
            String count = "SELECT COUNT(*)" + from + (joinedFilter ? view.joins : "") + where;
            total = jdbc.queryForObject(count, Long.class, args.toArray());
            sql += " LIMIT ? OFFSET ?";
            args.add(f.size);
            args.add((long) (f.page - 1) * f.size);
        }
        List<?> rows = jdbc.query(sql, new BeanPropertyRowMapper<>(view.dto), args.toArray());
        return new Page(rows, paged ? total : rows.size(), f.page, f.size);
    }

    private static void equal(StringBuilder where, List<Object> args, String column, Object value) {
        if (value == null || value instanceof String s && s.isBlank()) return;
        where.append(" AND ").append(column).append(" = ?");
        args.add(value);
    }
}
