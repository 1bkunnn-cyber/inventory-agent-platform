package org.mms.controller;

import org.mms.pojo.dto.MaterialDto;
import org.mms.pojo.entity.Material;
import org.mms.pojo.request.MaterialRequest;
import org.mms.pojo.util.ResponseMessage;
import org.mms.service.MaterialService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import org.mms.repository.InventoryLists;

@RestController
@RequestMapping("/api/materials")
public class MaterialController {
    @Autowired
    private org.mms.security.CurrentUser currentUser;
    @Autowired
    private MaterialService materialService;

    @Autowired
    private InventoryLists lists;

    @GetMapping
    public ResponseMessage<List<?>> list() {
        return ResponseMessage.success(lists.all(InventoryLists.View.ITEMS, currentUser.user()));
    }

    @GetMapping("/page")
    public ResponseMessage<InventoryLists.Page> page(@ModelAttribute InventoryLists.Filter filter) {
        return ResponseMessage.success(lists.page(InventoryLists.View.ITEMS, currentUser.user(), filter));
    }

    @GetMapping("/{id}")
    public ResponseMessage<MaterialDto> getById(@PathVariable Long id) {
        return ResponseMessage.success(materialService.getById(id)
                .convert());
    }

    @PostMapping
    public ResponseMessage<MaterialDto> create(@RequestBody MaterialRequest request) {
        currentUser.check(currentUser.manager());
        return ResponseMessage.success(materialService.create(request)
                .convert());
    }

    @PutMapping
    public ResponseMessage<MaterialDto> update(@RequestBody MaterialRequest request) {
        currentUser.check(currentUser.manager());
        return ResponseMessage.success(materialService.update(request)
                .convert());
    }

    @DeleteMapping("/{id}")
    public ResponseMessage<MaterialDto> delete(@PathVariable Long id) {
        currentUser.check(currentUser.manager());
        materialService.delete(id);
        return ResponseMessage.success(null);
    }

    @GetMapping("/check-number")
    public ResponseMessage<Boolean> checkNumberUnique(@RequestParam String number) {
        return ResponseMessage.success(materialService.checkNumberUnique(number));
    }

    @GetMapping("/next-number")
    public ResponseMessage<String> getNextCandidateNumber() {
        return ResponseMessage.success(materialService.getNextCandidateNumber());
    }
}