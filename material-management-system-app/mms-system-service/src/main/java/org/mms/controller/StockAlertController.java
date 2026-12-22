package org.mms.controller;

import org.mms.events.StockDeliveries;
import org.mms.pojo.util.ResponseMessage;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import java.util.List;

@RestController
public class StockAlertController {
    private final StockDeliveries deliveries;

    public StockAlertController(StockDeliveries deliveries) {
        this.deliveries = deliveries;
    }

    @GetMapping("/api/warehouses/alerts")
    public ResponseMessage<List<StockDeliveries.Alert>> alerts() {
        return ResponseMessage.success(deliveries.alerts());
    }
}
