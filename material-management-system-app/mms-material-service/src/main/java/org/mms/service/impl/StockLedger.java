package org.mms.service.impl;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;
import org.mms.exception.BusinessException;
import org.mms.pojo.entity.Material;
import org.mms.pojo.entity.MaterialInbound;
import org.mms.pojo.entity.MaterialOutbound;
import org.mms.repository.MaterialRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Component
@RequiredArgsConstructor
class StockLedger {
    private final MaterialRepository materials;
    private final EntityManager em;
    private final JdbcTemplate jdbc;

    static String number(String prefix) {
        return prefix + UUID.randomUUID().toString().replace("-", "");
    }

    static void requirePositive(int quantity) {
        if (quantity <= 0) throw new BusinessException("数量必须大于零");
    }

    void issue(MaterialOutbound order, Long actor) {
        requirePositive(order.getQuantity());
        post(order.getMaterial(), "OUTBOUND", order.getId(), -order.getQuantity(), actor);
    }

    void receive(MaterialInbound order, Long actor) {
        requirePositive(order.getQuantity());
        post(order.getMaterial(), "INBOUND", order.getId(), order.getQuantity(), actor);
    }

    private void post(Material material, String source, Long id, int delta, Long actor) {
        int rows = delta > 0 ? materials.addStock(material.getId(), delta)
                : materials.deductStock(material.getId(), -delta);
        if (rows != 1) throw new BusinessException("库存不足或超出库存上限");
        // 批量更新跳过一级缓存，锁定读取得记账时的仓库和余额。
        em.refresh(material, LockModeType.PESSIMISTIC_WRITE);
        jdbc.update("""
                INSERT INTO stock_movement
                (material_id, warehouse_id, source_type, source_id, delta, actor_id, created_at)
                VALUES (?, ?, ?, ?, ?, ?, CURRENT_TIMESTAMP)
                """, material.getId(), material.getWarehouse().getId(), source, id, delta, actor);
    }
}
