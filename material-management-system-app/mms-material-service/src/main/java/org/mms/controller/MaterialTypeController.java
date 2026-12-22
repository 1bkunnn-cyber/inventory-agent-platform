package org.mms.controller;

import org.mms.pojo.dto.MaterialTypeDto;
import org.mms.pojo.entity.MaterialType;
import org.mms.pojo.request.MaterialTypeRequest;
import org.mms.pojo.util.ResponseMessage;
import org.mms.service.MaterialTypeService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import org.mms.repository.InventoryLists;

@RestController
@RequestMapping("/api/material-types")
public class MaterialTypeController {
    @Autowired
    private org.mms.security.CurrentUser currentUser;
    @Autowired
    private MaterialTypeService materialTypeService;

    @Autowired
    private InventoryLists lists;

    @GetMapping
    public ResponseMessage<List<?>> list() {
        return ResponseMessage.success(lists.all(InventoryLists.View.TYPES, currentUser.user()));
    }

    @GetMapping("/page")
    public ResponseMessage<InventoryLists.Page> page(@ModelAttribute InventoryLists.Filter filter) {
        return ResponseMessage.success(lists.page(InventoryLists.View.TYPES, currentUser.user(), filter));
    }

    @GetMapping("/{id}")
    public ResponseMessage<MaterialTypeDto> getById(@PathVariable Long id) {
        return ResponseMessage.success(materialTypeService.getById(id)
                .convert());
    }

    @PostMapping
    public ResponseMessage<MaterialTypeDto> create(@RequestBody MaterialTypeRequest request) {
        currentUser.check(currentUser.manager());
        return ResponseMessage.success(materialTypeService.create(request)
                .convert());
    }

    @PutMapping
    public ResponseMessage<MaterialTypeDto> update(@RequestBody MaterialTypeRequest request) {
        currentUser.check(currentUser.manager());
        return ResponseMessage.success(materialTypeService.update(request)
                .convert());
    }

    @DeleteMapping("/{id}")
    public ResponseMessage<MaterialTypeDto> delete(@PathVariable Long id) {
        currentUser.check(currentUser.manager());
        materialTypeService.delete(id);
        return ResponseMessage.success(null);
    }
}