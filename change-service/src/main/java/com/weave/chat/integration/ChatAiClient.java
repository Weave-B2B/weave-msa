package com.weave.chat.integration;

import com.weave.chat.dto.ChatDtos.ChatAiRequest;
import com.weave.chat.dto.ChatDtos.ChatAiResponse;

public interface ChatAiClient {
    ChatAiResponse answer(ChatAiRequest request);
}
