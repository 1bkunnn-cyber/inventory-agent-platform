package org.mms.events;

import org.mms.security.CurrentUser;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

@Service
public class StockDeliveries {
    private final JdbcTemplate db;
    private final CurrentUser actor;

    public StockDeliveries(JdbcTemplate db, CurrentUser actor) {
        this.db = db;
        this.actor = actor;
    }

    public record Alert(long movementId, long materialId, String name, int quantity,
                        int threshold, LocalDateTime createdAt) {}

    public List<Alert> alerts() {
        actor.check(actor.manager());
        return db.query("""
                SELECT movement_id,material_id,material_name,quantity,threshold_value,created_at
                FROM stock_alert ORDER BY created_at DESC,movement_id DESC LIMIT 100
                """, (rs, i) -> new Alert(rs.getLong(1), rs.getLong(2), rs.getString(3),
                rs.getInt(4), rs.getInt(5), rs.getTimestamp(6).toLocalDateTime()));
    }

    public record Delivery(long id, int attempts) {}

    public List<Delivery> due() {
        // An auto-increment high-water mark can skip late commits. Discover missing receipts instead.
        db.update("""
                INSERT INTO stock_delivery (movement_id)
                SELECT m.id FROM stock_movement m
                LEFT JOIN stock_delivery d ON d.movement_id=m.id
                WHERE d.movement_id IS NULL ORDER BY m.id LIMIT 64
                ON DUPLICATE KEY UPDATE movement_id=stock_delivery.movement_id
                """);
        return db.query("""
                SELECT movement_id,attempts FROM stock_delivery
                WHERE consumed_at IS NULL AND next_attempt_at <= NOW(6)
                ORDER BY next_attempt_at,movement_id LIMIT 64
                """, (rs, i) -> new Delivery(rs.getLong(1), rs.getInt(2)));
    }

    public boolean claim(Delivery item) {
        return db.update("""
                UPDATE stock_delivery SET next_attempt_at=TIMESTAMPADD(SECOND, ?, NOW(6)), attempts=attempts+1
                WHERE movement_id=? AND consumed_at IS NULL AND next_attempt_at <= NOW(6)
                """, Math.min(120, 10 << Math.min(item.attempts(), 4)), item.id()) == 1;
    }

    @Transactional
    public boolean consume(long id) {
        // Acquiring the receipt and writing the snapshot commit or roll back together.
        int acquired = db.update("""
                UPDATE stock_delivery SET consumed_at=NOW(6)
                WHERE movement_id=? AND consumed_at IS NULL
                """, id);
        if (acquired == 0) return false;
        db.update("""
                INSERT INTO stock_alert(movement_id,material_id,material_name,quantity,threshold_value,created_at)
                SELECT s.id,m.id,m.name,m.quantity,50,NOW(6)
                FROM stock_movement s JOIN materials m ON m.id=s.material_id
                WHERE s.id=? AND m.quantity<=50
                """, id);
        return true;
    }
}
