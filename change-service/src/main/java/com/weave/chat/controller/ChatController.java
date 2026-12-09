package com.weave.chat.controller;

import com.weave.chat.dto.ChatDtos.ChatMessagesResponse;
import com.weave.chat.dto.ChatDtos.SendChatMessageRequest;
import com.weave.chat.dto.ChatDtos.SendChatMessageResponse;
import com.weave.chat.service.ChatService;
import com.weave.global.auth.CurrentMember;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/projects/{projectId}/change-requests/{changeRequestId}/chat")
@RequiredArgsConstructor
public class ChatController {

    private final ChatService chatService;

    @GetMapping("/messages")
    public ResponseEntity<ChatMessagesResponse> getMessages(
            @PathVariable("projectId") UUID projectId,
            @PathVariable("changeRequestId") UUID changeRequestId,
            CurrentMember member
    ) {
        return ResponseEntity.ok(
                chatService.getMessages(projectId, changeRequestId, member.companyMemberId())
        );
    }

    @PostMapping("/messages")
    public ResponseEntity<SendChatMessageResponse> sendMessage(
            @PathVariable("projectId") UUID projectId,
            @PathVariable("changeRequestId") UUID changeRequestId,
            @Valid @RequestBody SendChatMessageRequest request,
            CurrentMember member
    ) {
        return ResponseEntity.ok(
                chatService.sendMessage(projectId, changeRequestId, member.companyMemberId(), request)
        );
    }
}
