package com.doctrace.rag.engine.elasticsearch;

import com.doctrace.rag.common.exception.BusinessException;
import com.doctrace.rag.common.exception.ForbiddenException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.net.http.HttpClient;
import java.net.http.HttpResponse;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class ElasticsearchChunkIndexServiceTest {
    private final HttpClient client = mock(HttpClient.class);
    private final ElasticsearchChunkIndexService service = new ElasticsearchChunkIndexService(
            new ObjectMapper(), client, "localhost", 9200, "http", "chunks");

    @SuppressWarnings("unchecked")
    private void reply(int code, String body) throws Exception {
        var response = mock(HttpResponse.class);
        when(response.statusCode()).thenReturn(code);
        when(response.body()).thenReturn(body);
        when(client.send(any(), any())).thenReturn(response);
    }

    @Test
    @DisplayName("ES 正常零命中只发一次只读查询")
    void emptyHits() throws Exception {
        reply(200, "{\"hits\":{\"hits\":[]}}");
        assertThat(service.search(1L, "检索", 5)).isEmpty();
        verify(client).send(argThat(req -> req.uri().getPath().equals("/chunks/_search")), any());
        verifyNoMoreInteractions(client);
    }

    @ParameterizedTest
    @ValueSource(ints = {401, 404, 503})
    @DisplayName("索引缺失、密钥失效或服务异常不能当作零命中")
    void httpFailure(int status) throws Exception {
        reply(status, "upstream details");
        assertThatThrownBy(() -> service.search(1L, "检索", 5))
                .isInstanceOf(BusinessException.class).hasMessageContaining("HTTP " + status)
                .hasMessageNotContaining("upstream details");
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"timed_out\":true,\"hits\":{\"hits\":[]}}",
            "{\"_shards\":{\"failed\":1},\"hits\":{\"hits\":[]}}"})
    @DisplayName("响应不完整、超时或分片失败均触发通道降级")
    void partialResponse(String body) throws Exception {
        reply(200, body);
        assertThatThrownBy(() -> service.search(1L, "检索", 5)).isInstanceOf(BusinessException.class);
    }

    @Test
    @DisplayName("禁止返回其他群组的切片")
    void rejectsForeignGroup() throws Exception {
        reply(200, "{\"hits\":{\"hits\":[{\"_source\":{\"groupId\":2}}]}}");
        assertThatThrownBy(() -> service.search(1L, "检索", 5)).isInstanceOf(ForbiddenException.class);
    }
}
