package org.mms.controller;

import org.mms.pojo.dto.MaterialInboundDto;
import org.mms.pojo.entity.MaterialInbound;
import org.mms.pojo.request.MaterialInboundRequest;
import org.mms.pojo.request.MaterialInboundReviewRequest;
import org.mms.pojo.util.ResponseMessage;
import org.mms.service.InboundService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import org.mms.repository.InventoryLists;

@RestController
@RequestMapping("/api/material-inbounds")
public class MaterialInboundController {
    @Autowired
    private org.mms.security.CurrentUser currentUser;
    @Autowired
    private InboundService inboundService;

    @Autowired
    private InventoryLists lists;

    @GetMapping
    public ResponseMessage<List<?>> list() {
        return ResponseMessage.success(lists.all(InventoryLists.View.INBOUND, currentUser.user()));
    }

    @GetMapping("/page")
    public ResponseMessage<InventoryLists.Page> page(@ModelAttribute InventoryLists.Filter filter) {
        return ResponseMessage.success(lists.page(InventoryLists.View.INBOUND, currentUser.user(), filter));
    }

    private boolean visible(org.mms.pojo.entity.User viewer, MaterialInbound order) {
        return "MANAGER".equals(viewer.getRole())
                || (order.getOperator() != null && viewer.getId().equals(order.getOperator().getId()));
    }

    @GetMapping("/{id}")
    public ResponseMessage<MaterialInboundDto> getById(@PathVariable Long id) {
        var viewer = currentUser.user();
        var order = inboundService.getById(id);
        currentUser.check(visible(viewer, order));
        return ResponseMessage.success(order.convert());
    }

    @PostMapping
    public ResponseMessage<MaterialInboundDto> create(@RequestBody MaterialInboundRequest request) {
        return ResponseMessage.success(inboundService.create(request, currentUser.id())
                .convert());
    }

    @PutMapping
    public ResponseMessage<MaterialInboundDto> update(@RequestBody MaterialInboundRequest request) {
        return ResponseMessage.success(inboundService.update(request, currentUser.id())
                .convert());
    }

    @PutMapping("/review")
    public ResponseMessage<MaterialInboundDto> review(@RequestBody MaterialInboundReviewRequest request) {
        currentUser.check(currentUser.manager());
        return ResponseMessage.success(inboundService.review(request, currentUser.id())
                .convert());
    }

    @DeleteMapping("/{id}")
    public ResponseMessage<MaterialInboundDto> delete(@PathVariable Long id) {
        inboundService.delete(id, currentUser.id());
        return ResponseMessage.success(null);
    }

    @GetMapping("/next-number")
    public ResponseMessage<String> getNextCandidateNumber() {
        return ResponseMessage.success(inboundService.getNextCandidateNumber());
    }
}
