package org.mms.controller;

import org.mms.pojo.dto.MaterialOutboundDto;
import org.mms.pojo.entity.MaterialOutbound;
import org.mms.pojo.request.MaterialOutboundRequest;
import org.mms.pojo.request.MaterialOutboundReviewRequest;
import org.mms.pojo.util.ResponseMessage;
import org.mms.service.OutboundService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import org.mms.repository.InventoryLists;

@RestController
@RequestMapping("/api/material-outbounds")
public class MaterialOutboundController {
    @Autowired
    private org.mms.security.CurrentUser currentUser;
    @Autowired
    private OutboundService outboundService;

    @Autowired
    private InventoryLists lists;

    @GetMapping
    public ResponseMessage<List<?>> list() {
        return ResponseMessage.success(lists.all(InventoryLists.View.OUTBOUND, currentUser.user()));
    }

    @GetMapping("/page")
    public ResponseMessage<InventoryLists.Page> page(@ModelAttribute InventoryLists.Filter filter) {
        return ResponseMessage.success(lists.page(InventoryLists.View.OUTBOUND, currentUser.user(), filter));
    }

    private boolean visible(org.mms.pojo.entity.User viewer, MaterialOutbound order) {
        return "MANAGER".equals(viewer.getRole())
                || (order.getOperator() != null && viewer.getId().equals(order.getOperator().getId()));
    }

    @GetMapping("/{id}")
    public ResponseMessage<MaterialOutboundDto> getById(@PathVariable Long id) {
        var viewer = currentUser.user();
        var order = outboundService.getById(id);
        currentUser.check(visible(viewer, order));
        return ResponseMessage.success(order.convert());
    }

    @PostMapping
    public ResponseMessage<MaterialOutboundDto> create(@RequestBody MaterialOutboundRequest request) {
        return ResponseMessage.success(outboundService.create(request, currentUser.id())
                .convert());
    }

    @PutMapping()
    public ResponseMessage<MaterialOutboundDto> update(@RequestBody MaterialOutboundRequest request) {
        return ResponseMessage.success(outboundService.update(request, currentUser.id())
                .convert());
    }

    @PutMapping("/review")
    public ResponseMessage<MaterialOutboundDto> review(@RequestBody MaterialOutboundReviewRequest request) {
        currentUser.check(currentUser.manager());
        return ResponseMessage.success(outboundService.review(request, currentUser.id())
                .convert());
    }

    @DeleteMapping("/{id}")
    public ResponseMessage<?> delete(@PathVariable Long id) {
        outboundService.delete(id, currentUser.id());
        return ResponseMessage.success(null);
    }

    @GetMapping("/next-number")
    public ResponseMessage<String> getNextCandidateNumber() {
        return ResponseMessage.success(outboundService.getNextCandidateNumber());
    }
}