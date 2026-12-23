package org.mms;

import java.nio.file.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.mms.exception.BusinessException;
import org.mms.pojo.request.UserRegisterRequest;
import org.mms.security.CurrentUser;
import org.mms.service.UserService;
import org.mms.service.impl.UserServiceImpl;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@DataJpaTest(showSql=false, properties={
    "spring.datasource.url=jdbc:h2:mem:invites;MODE=MySQL;DB_CLOSE_DELAY=-1",
    "spring.datasource.driver-class-name=org.h2.Driver","spring.jpa.hibernate.ddl-auto=none",
    "spring.jpa.database-platform=org.hibernate.dialect.H2Dialect",
    "spring.cloud.nacos.discovery.enabled=false","FLOW_DEMO_REGISTRATION=false"})
@AutoConfigureTestDatabase(replace=AutoConfigureTestDatabase.Replace.NONE)
@Import(UserServiceImpl.class)
@Transactional(propagation=Propagation.NOT_SUPPORTED)
class InvitationTest {
    @Autowired UserService service;
    @Autowired JdbcTemplate db;
    @MockBean CurrentUser actor;
    @MockBean PasswordEncoder encoder;
    static final String CODE="a".repeat(64);
    @BeforeEach void setup() throws Exception {
        db.execute("create table if not exists users(id bigint auto_increment primary key, username varchar(255) unique, password varchar(255), position varchar(255), role varchar(32))");
        for(String statement:Files.readString(Path.of("../../demo/V19__access.sql")).replace(" ENGINE=InnoDB","").split(";"))
            if(!statement.isBlank())db.execute(statement);
        db.update("delete from users");
        db.update("delete from flow_registration_invite");
        db.update("insert into flow_registration_invite(digest,expiresAt) values(?, '2099-01-01')","ffe054fe7ae0cb6dc65c3af9b61d5209f439851db43d0ba5997337df154668eb");
        when(encoder.encode(any())).thenReturn("encoded");
    }
    long register(String name,String code) {
        var r=new UserRegisterRequest();
        r.setUsername(name); r.setPassword("secret-password"); r.setPosition("ops"); r.setInviteCode(code);
        return service.register(r).getId();
    }
    @Test void invalidExpiredRevoked() {
        assertThrows(BusinessException.class,()->register("a",null));
        assertThrows(BusinessException.class,()->register("b","b".repeat(64)));
        db.update("update flow_registration_invite set expiresAt='2000-01-01'");
        assertThrows(BusinessException.class,()->register("c",CODE));
        db.update("update flow_registration_invite set expiresAt='2099-01-01',revokedAt=current_timestamp");
        assertThrows(BusinessException.class,()->register("d",CODE));
        assertEquals(0,db.queryForObject("select count(*) from users",Integer.class));
    }
    @Test void failedConsumptionRollsBackAccount() {
        db.execute("alter table flow_registration_invite add constraint inject check(consumedBy is null)");
        try {
            assertThrows(org.springframework.dao.DataIntegrityViolationException.class,()->register("again",CODE));
            assertEquals(0,db.queryForObject("select count(*) from users",Integer.class));
        } finally { db.execute("alter table flow_registration_invite drop constraint inject"); }
        assertTrue(register("again",CODE)>0);
    }
    @Test void singleWinner() throws Exception {
        try(var pool=Executors.newFixedThreadPool(2)) {
            var gate=new CyclicBarrier(2);
            Callable<Long> task=()->{
                gate.await(5,TimeUnit.SECONDS);
                try { return register(Thread.currentThread().getName(),CODE); }
                catch(BusinessException denied){return 0L;}
            };
            var a=pool.submit(task);var b=pool.submit(task);
            long first=a.get(10,TimeUnit.SECONDS),second=b.get(10,TimeUnit.SECONDS);
            assertTrue((first==0) ^ (second==0));
            assertEquals(first+second,db.queryForObject("select consumedBy from flow_registration_invite",Long.class));
            assertEquals("EMPLOYEE",db.queryForObject("select role from users",String.class));
        }
    }
}
