package org.mms.controller;

import org.mms.pojo.dto.AnnouncementDto;
import org.mms.pojo.entity.Announcement;
import org.mms.pojo.request.AnnouncementRequest;
import org.mms.pojo.util.ResponseMessage;
import org.mms.service.AnnouncementService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/announcements")
public class AnnouncementController {
    @Autowired
    private AnnouncementService announcementService;

    @GetMapping
    public ResponseMessage<List<AnnouncementDto>> list() {
        return ResponseMessage.success(announcementService.list()
                .stream()
                .map(Announcement::convert2Dto)
                .toList());
    }

    @GetMapping("/{id}")
    public ResponseMessage<AnnouncementDto> getById(@PathVariable Long id) {
        return ResponseMessage.success(announcementService.getById(id)
                .convert2Dto());
    }

    @PostMapping
    public ResponseMessage<?> create(@RequestBody AnnouncementRequest request) {
        return ResponseMessage.success(announcementService.create(request)
                .convert2Dto());
    }

    @PutMapping
    public ResponseMessage<?> update(@RequestBody AnnouncementRequest request) {
        return ResponseMessage.success(announcementService.update(request)
                .convert2Dto());
    }

    @DeleteMapping("/{id}")
    public ResponseMessage<?> delete(@PathVariable Long id) {
        announcementService.delete(id);
        return ResponseMessage.success(null);
    }
}