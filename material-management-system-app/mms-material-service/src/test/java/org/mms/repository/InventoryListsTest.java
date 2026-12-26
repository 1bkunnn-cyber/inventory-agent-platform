package org.mms.repository;

import org.junit.jupiter.api.Test;
import org.mms.pojo.entity.User;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mms.repository.InventoryLists.View.*;

class InventoryListsTest {
    @Test
    void databaseFiltersBeforeCountAndLimit() {
        var db = new JdbcTemplate(new DriverManagerDataSource("jdbc:h2:mem:lists;MODE=MySQL;DB_CLOSE_DELAY=-1"));
        db.execute("create table users(id bigint, username varchar, position varchar)");
        db.execute("create table warehouses(id bigint, name varchar)");
        db.execute("create table material_types(id bigint, name varchar, type_number varchar, description varchar, create_time timestamp)");
        db.execute("create table materials(id bigint, name varchar, material_number varchar, material_type_id bigint, warehouse_id bigint, quantity int, status varchar, create_time timestamp)");
        db.execute("""
                create table material_applications(id bigint, material_id bigint, quantity int, status varchar,
                apply_reason varchar, urgency varchar, applicant_id bigint, reviewer_id bigint,
                review_comments varchar, create_time timestamp, review_time timestamp)
                """);
        db.execute("create table stock_ins(id bigint, material_id bigint, quantity int, status varchar, operator_id bigint, reviewer_id bigint, inbound_number varchar, inbound_time timestamp, expiration_date date)");
        db.execute("create table stock_outs(id bigint, material_id bigint, quantity int, status varchar, operator_id bigint, reviewer_id bigint, outbound_number varchar, outbound_time timestamp, application_id bigint)");
        db.update("insert into users values(7,'employee','采购'),(8,'other','财务')");
        db.update("insert into warehouses values(1,'东仓')");
        db.update("insert into material_types values(1,'耗材','T01',null,now())");
        db.update("insert into materials values(1,'纸','M01',1,1,50,'正常',now()),(2,'笔','M02',1,1,1,'正常',now()),(3,'尺','M03',1,1,51,'正常',now())");
        db.update("""
                insert into material_applications values
                (1,1,1,'待审核','100%','普通',7,null,null,now(),null),
                (2,1,1,'待审核','1000','普通',7,null,null,now(),null),
                (3,1,1,'待审核','100%','普通',8,null,null,now(),null)
                """);
        db.update("insert into stock_ins values(1,1,2,'通过',7,8,'IN1',now(),null),(2,1,3,'通过',8,7,'IN2',now(),null)");
        db.update("insert into stock_outs values(1,1,2,'通过',7,8,'OUT1',now(),null),(2,1,3,'通过',8,7,'OUT2',now(),null)");
        var lists = new InventoryLists(db);
        User user = new User();
        user.setId(7L);
        user.setRole("EMPLOYEE");
        var f = new InventoryLists.Filter();
        f.setSize(1);
        f.setPage(2);
        f.setStatus("待审核");
        var page = lists.page(APPLICATIONS, user, f);
        assertEquals(2, page.total());
        var row = (InventoryLists.Application) page.records().get(0);
        assertEquals(1L, row.getId());
        assertEquals("东仓", row.getWarehouseName());
        assertEquals("采购", row.getApplicantName());
        f.setKeyword("%");
        assertEquals(1, lists.page(APPLICATIONS, user, f).total());
        assertTrue(lists.page(APPLICATIONS, user, f).records().isEmpty());
        f.setPage(1);
        f.setKeyword("纸");
        f.setStatus(null);
        for (var view : new InventoryLists.View[]{INBOUND, OUTBOUND}) {
            assertEquals(1, lists.page(view, user, f).total());
            assertEquals(1, lists.all(view, user).size());
        }
        assertEquals(2, lists.all(APPLICATIONS, user).size());
        var day = new InventoryLists.Filter();
        var now = db.queryForObject("select outbound_time from stock_outs where id=1", java.time.LocalDateTime.class);
        day.setIssueDay(now.toLocalDate().toString());
        day.setAsOf(now.toString());
        assertEquals(1, lists.page(OUTBOUND, user, day).total());
        day.setKeyword("OUT1");
        assertEquals(0, lists.page(OUTBOUND, user, day).total());
        day.setKeyword(null);
        day.setAsOf(now.minusSeconds(1).toString());
        assertEquals(0, lists.page(OUTBOUND, user, day).total());
        day.setAsOf("invalid");
        assertThrows(ResponseStatusException.class, () -> lists.page(OUTBOUND, user, day));
        var deepLink = new InventoryLists.Filter();
        deepLink.setDocumentId(3L);
        assertEquals(0, lists.page(APPLICATIONS, user, deepLink).total());
        user.setRole("MANAGER");
        assertEquals(1, lists.page(APPLICATIONS, user, deepLink).total());
        assertEquals(3, lists.all(APPLICATIONS, user).size());
        f.setKeyword(null);
        f.setLowStock(true);
        f.setWarehouseId(1L);
        var stock = lists.page(ITEMS, user, f);
        assertEquals(2, stock.total());
        var item = (InventoryLists.Item) stock.records().get(0);
        assertEquals(2L, item.getId());
        assertTrue(item.isLowStock());
        assertEquals("耗材", item.getTypeName());
        assertEquals(1, lists.page(TYPES, user, f).total());
        f.setSize(101);
        assertThrows(ResponseStatusException.class, () -> lists.page(ITEMS, user, f));
    }
}
