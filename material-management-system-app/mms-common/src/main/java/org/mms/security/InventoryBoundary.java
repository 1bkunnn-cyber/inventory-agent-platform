package org.mms.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.Set;

/** Historical warehouse data belongs to tenant 1. All new tenants use the Flow ledger. */
@Component
public class InventoryBoundary implements WebMvcConfigurer, HandlerInterceptor {
    private static final Set<String> CONTROLLERS = Set.of(
        "InventoryReportController", "MaterialApplicationController", "MaterialController",
        "MaterialInboundController", "MaterialOutboundController", "MaterialTypeController",
        "AgentController", "StockAlertController", "WarehouseController",
        "TransportationController", "VehicleController");
    private final CurrentUser user;
    private final JdbcTemplate db;

    public InventoryBoundary(CurrentUser user, JdbcTemplate db) {
        this.user = user;
        this.db = db;
    }

    @Override public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(this);
    }

    @Override public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (handler instanceof HandlerMethod method && CONTROLLERS.contains(method.getBeanType().getSimpleName())) {
            String tenant = request.getHeader("X-Tenant-Id");
            user.check(tenant == null || tenant.equals("1"));
            user.check(Boolean.TRUE.equals(db.queryForObject(
                "select exists(select 1 from flow_member where tenantId=1 and userId=?)",
                Boolean.class, user.id())));
        }
        return true;
    }
}
