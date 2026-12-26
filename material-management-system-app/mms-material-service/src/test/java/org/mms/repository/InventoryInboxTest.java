package org.mms.repository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mms.controller.InventoryInboxController;
import org.mms.pojo.entity.User;
import org.mms.security.CurrentUser;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class InventoryInboxTest {
    private JdbcTemplate db;
    private InventoryInbox inbox;
    private final User viewer = new User();

    @BeforeEach
    void setup() {
        db = new JdbcTemplate(new DriverManagerDataSource("jdbc:h2:mem:" + UUID.randomUUID()
                + ";MODE=MySQL;DB_CLOSE_DELAY=-1"));
        db.execute("CREATE TABLE materials(id BIGINT PRIMARY KEY, name VARCHAR)");
        db.execute("""
                CREATE TABLE material_applications(id BIGINT PRIMARY KEY, applicant_id BIGINT, material_id BIGINT,
                    quantity INT, status VARCHAR, create_time TIMESTAMP, review_time TIMESTAMP)
                """);
        db.execute("""
                CREATE TABLE stock_ins(id BIGINT PRIMARY KEY, operator_id BIGINT, material_id BIGINT,
                    quantity INT, status VARCHAR, inbound_time TIMESTAMP)
                """);
        db.execute("""
                CREATE TABLE stock_outs(id BIGINT PRIMARY KEY, operator_id BIGINT, material_id BIGINT,
                    quantity INT, status VARCHAR, outbound_time TIMESTAMP, application_id BIGINT)
                """);
        db.update("INSERT INTO materials VALUES (1, '手套')");
        viewer.setId(7L);
        viewer.setRole("EMPLOYEE");
        inbox = new InventoryInbox(new NamedParameterJdbcTemplate(db));
    }

    @Test
    void managerQueueExcludesOwnOrdersAndUpdatesOnReview() {
        db.update("""
                INSERT INTO material_applications VALUES
                (1,7,1,5,'待审核','2026-01-01',NULL), (2,8,1,1,'待审核','2026-01-02',NULL)
                """);
        db.update("INSERT INTO stock_ins VALUES (1,7,1,2,'PENDING',now()), (2,8,1,2,'待审核','2026-01-03')");
        db.update("INSERT INTO stock_outs VALUES (1,8,1,3,'待审核','2026-01-04',NULL)");
        viewer.setRole("MANAGER");
        CurrentUser auth = mock(CurrentUser.class);
        when(auth.user()).thenReturn(viewer);
        var controller = new InventoryInboxController(auth, inbox);
        var queue = controller.page(1).getData();
        assertEquals(3, queue.total());
        assertEquals(List.of("outbound","inbound","application"),
                queue.items().stream().map(InventoryInbox.Item::kind).toList());
        assertEquals("手套", queue.items().get(0).materialName());
        assertEquals("领用申请 #2", queue.items().get(2).title());
        db.update("UPDATE material_applications SET status='通过',review_time='2026-01-05' WHERE id=2");
        assertEquals(2, controller.page(1).getData().total());
        viewer.setRole("EMPLOYEE");
        assertEquals(0, controller.page(1).getData().total());
        viewer.setId(8L);
        var result = controller.page(1).getData();
        assertEquals(1, result.total());
        assertEquals(5, result.items().get(0).time().getDayOfMonth());
    }

    @Test
    void ownResultsOnlyNoImplicitIssuesOrOtherUsersEvenForAdmin() {
        db.update("""
                INSERT INTO material_applications VALUES
                (1,7,1,5,'未通过','2026-02-01','2026-02-04'),(2,8,1,5,'通过',now(),now())
                """);
        db.update("INSERT INTO stock_ins VALUES (1,7,1,2,'拒绝','2026-02-03'), (2,8,1,2,'通过',now())");
        db.update("""
                INSERT INTO stock_outs VALUES (1,7,1,3,'通过','2026-02-02',NULL),
                (2,8,1,5,'通过',now(),NULL),(3,7,1,5,'通过',now(),2)
                """);
        for (String role : List.of("EMPLOYEE", "ADMIN")) {
            viewer.setRole(role);
            var result = inbox.page(viewer, 1);
            assertEquals(3, result.total());
            assertEquals(List.of("未通过","拒绝","通过"),
                    result.items().stream().map(InventoryInbox.Item::status).toList());
            assertTrue(result.items().stream().allMatch(item -> item.id() == 1));
        }
    }

    @Test
    void orderIsDeterministicAcrossEqualTimesAndPageBoundaries() {
        for (int i = 1; i <= 21; i++) {
            db.update("INSERT INTO stock_ins VALUES (?,7,1,1,'通过','2026-01-01')", i);
        }
        db.update("INSERT INTO stock_outs VALUES (1,7,1,1,'通过','2026-01-01',NULL)");
        var first = inbox.page(viewer, 1);
        assertEquals(22, first.total());
        assertEquals(20, first.items().size());
        assertEquals(2, first.items().get(19).id());
        var second = inbox.page(viewer, 2);
        assertEquals(List.of("入库单 #1", "出库单 #1"),
                second.items().stream().map(InventoryInbox.Item::title).toList());
        assertTrue(inbox.page(viewer, Integer.MAX_VALUE).items().isEmpty());
        assertEquals(400, assertThrows(ResponseStatusException.class, () -> inbox.page(viewer, 0))
                .getStatusCode().value());
    }
}
