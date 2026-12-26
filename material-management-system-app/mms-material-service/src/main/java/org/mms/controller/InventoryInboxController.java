package org.mms.controller;

import lombok.RequiredArgsConstructor;
import org.mms.pojo.util.ResponseMessage;
import org.mms.repository.InventoryInbox;
import org.mms.security.CurrentUser;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class InventoryInboxController {
    private final CurrentUser currentUser;
    private final InventoryInbox inbox;

    @GetMapping("/api/material-applications/inbox")
    public ResponseMessage<InventoryInbox.Page> page(@RequestParam(name = "page", defaultValue = "1") int page) {
        return ResponseMessage.success(inbox.page(currentUser.user(), page));
    }
}
