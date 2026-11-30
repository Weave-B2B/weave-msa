package com.weave.global.internalapi;

import com.fasterxml.jackson.databind.JavaType;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.ErrorCode;
import java.io.IOException;
import java.net.URI;
import java.time.Duration;
import java.util.Optional;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/** 내부 서비스 호출의 인증, 시간 제한, 오류 변환을 공통 처리한다. */
public class InternalApiClient {
    private final RestClient client;
    private final ErrorCode notConnected;
    private final ObjectMapper objectMapper = JsonMapper.builder()
            .findAndAddModules()
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
            .build();

    public InternalApiClient(String baseUrl, String token, Duration timeout, ErrorCode notConnected) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(timeout);
        factory.setReadTimeout(timeout);
        MappingJackson2HttpMessageConverter converter = new MappingJackson2HttpMessageConverter(objectMapper);
        this.client = RestClient.builder()
                .baseUrl(baseUrl)
                .requestFactory(factory)
                .messageConverters(converters -> converters.add(0, converter))
                .defaultHeader("X-Internal-Token", token)
                .build();
        this.notConnected = notConnected;
    }

    public <T> T get(String path, Class<T> type, Object... uriVars) {
        return exchange(client.get().uri(path, uriVars), objectMapper.constructType(type), false);
    }

    public <T> Optional<T> getOptional(String path, Class<T> type, Object... uriVars) {
        return Optional.ofNullable(exchange(client.get().uri(path, uriVars), objectMapper.constructType(type), true));
    }

    public <T> T get(String path, ParameterizedTypeReference<T> type, Object... uriVars) {
        return exchange(client.get().uri(path, uriVars), objectMapper.getTypeFactory().constructType(type.getType()), false);
    }

    public <T> T getWithHeader(String path, Class<T> type, String header, Object value, Object... uriVars) {
        return exchange(client.get().uri(path, uriVars).header(header, String.valueOf(value)), objectMapper.constructType(type), false);
    }

    public <T> T post(String path, Object body, Class<T> type, Object... uriVars) {
        return exchange(client.post().uri(path, uriVars).body(body), objectMapper.constructType(type), false);
    }

    public <T> T post(String path, Object body, ParameterizedTypeReference<T> type, Object... uriVars) {
        return exchange(client.post().uri(path, uriVars).body(body), objectMapper.getTypeFactory().constructType(type.getType()), false);
    }

    public void postNoContent(String path, Object body, Object... uriVars) {
        exchange(client.post().uri(path, uriVars).body(body), objectMapper.constructType(Void.class), true);
    }

    private <T> T exchange(RestClient.RequestHeadersSpec<?> request, JavaType type, boolean allowEmpty) {
        try {
            return request.exchange((ignored, response) -> read(response, type, allowEmpty));
        } catch (BusinessException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new BusinessException(notConnected);
        }
    }

    private <T> T read(org.springframework.http.client.ClientHttpResponse response, JavaType type,
            boolean allowEmpty) throws IOException {
        HttpStatusCode status = response.getStatusCode();
        byte[] bytes = response.getBody().readAllBytes();
        if (status.is4xxClientError() && status.value() != 401) {
            try {
                RemoteError error = objectMapper.readValue(bytes, RemoteError.class);
                if (error.code() == null || error.message() == null) {
                    throw new IOException("invalid remote error");
                }
                throw new RemoteBusinessException(status, error.code(), error.message(), error.retryable());
            } catch (RemoteBusinessException exception) {
                throw exception;
            } catch (Exception exception) {
                throw new BusinessException(notConnected);
            }
        }
        if (status.isError() || bytes.length == 0) {
            if (status.value() == 204 && allowEmpty) {
                return null;
            }
            throw new BusinessException(notConnected);
        }
        return objectMapper.readValue(bytes, type);
    }

    private record RemoteError(String code, String message, boolean retryable) {
    }
}
