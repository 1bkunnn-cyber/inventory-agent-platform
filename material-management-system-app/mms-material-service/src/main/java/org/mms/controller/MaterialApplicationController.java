package org.mms.controller;

import org.mms.pojo.dto.MaterialApplicationDto;
import org.mms.pojo.entity.MaterialApplication;
import org.mms.pojo.request.MaterialApplicationCreateRequest;
import org.mms.pojo.request.MaterialApplicationReviewRequest;
import org.mms.pojo.request.MaterialApplicationUpdateRequest;
import org.mms.pojo.util.ResponseMessage;
import org.mms.service.MaterialApplicationService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import org.mms.repository.InventoryLists;

@RestController
@RequestMapping("/api/material-applications")
public class MaterialApplicationController {

    @Autowired
    private org.mms.security.CurrentUser currentUser;
    @Autowired
    private MaterialApplicationService applicationService;

    @Autowired
    private InventoryLists lists;

    @GetMapping
    public ResponseMessage<List<?>> list() {
        return ResponseMessage.success(lists.all(InventoryLists.View.APPLICATIONS, currentUser.user()));
    }

    @GetMapping("/page")
    public ResponseMessage<InventoryLists.Page> page(@ModelAttribute InventoryLists.Filter filter) {
        return ResponseMessage.success(lists.page(InventoryLists.View.APPLICATIONS, currentUser.user(), filter));
    }

    private boolean visible(org.mms.pojo.entity.User viewer, MaterialApplication order) {
        return "MANAGER".equals(viewer.getRole())
                || (order.getApplicant() != null && viewer.getId().equals(order.getApplicant().getId()));
    }

    @GetMapping("/{id}")
    public ResponseMessage<MaterialApplicationDto> getById(@PathVariable Long id) {
        var viewer = currentUser.user();
        var order = applicationService.getById(id);
        currentUser.check(visible(viewer, order));
        return ResponseMessage.success(order.convertToDto());
    }

    @Autowired
    private org.mms.service.impl.ApplicationSubmission submissions;

    @PostMapping
    public ResponseMessage<MaterialApplicationDto> create(@RequestBody MaterialApplicationCreateRequest request,
            @RequestHeader(value = "Idempotency-Key", required = false) String key) {
        return ResponseMessage.success(submissions.submit(request, currentUser.id(), key));
    }

    @PutMapping
    public ResponseMessage<MaterialApplicationDto> update(@RequestBody MaterialApplicationUpdateRequest request) {
        return ResponseMessage.success(applicationService.update(request, currentUser.id())
                .convertToDto());
    }


    @PutMapping("/review")
    public ResponseMessage<MaterialApplicationDto> review(@RequestBody MaterialApplicationReviewRequest request) {
        currentUser.check(currentUser.manager());
        return ResponseMessage.success(applicationService.review(request, currentUser.id())
                .convertToDto());
    }

    @DeleteMapping("/{id}")
    public ResponseMessage<?> delete(@PathVariable Long id) {
        applicationService.delete(id, currentUser.id());
        return ResponseMessage.success(null);
    }
}
