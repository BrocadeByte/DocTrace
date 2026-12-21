package com.doctrace.rag.document.service;

import com.doctrace.rag.auth.CurrentUserService;
import com.doctrace.rag.common.exception.BusinessException;
import com.doctrace.rag.document.mapper.DocumentMapper;
import com.doctrace.rag.document.mapper.DocumentUploadChunkMapper;
import com.doctrace.rag.document.mapper.DocumentUploadSessionMapper;
import com.doctrace.rag.document.model.dto.UploadChunkRequest;
import com.doctrace.rag.document.model.dto.UploadInitRequest;
import com.doctrace.rag.document.model.entity.DocumentEntity;
import com.doctrace.rag.document.model.entity.DocumentUploadChunkEntity;
import com.doctrace.rag.document.model.entity.DocumentUploadSessionEntity;
import com.doctrace.rag.engine.storage.ObjectStorageService;
import com.doctrace.rag.group.service.GroupMembershipService;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.mock.web.MockMultipartFile;

import java.io.ByteArrayInputStream;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ChunkedUploadTest {
    private static final String HASH = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad";
    private static final String KEY = "uploads/1/task/chunks/0";
    @Mock DocumentMapper documents;
    @Mock DocumentUploadSessionMapper sessions;
    @Mock DocumentUploadChunkMapper chunks;
    @Mock GroupMembershipService groups;
    @Mock ObjectStorageService storage;
    @Mock ApplicationEventPublisher events;
    @InjectMocks DocumentUploadService service;

    @BeforeAll
    static void initMappings() {
        var assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "test");
        TableInfoHelper.initTableInfo(assistant, DocumentUploadSessionEntity.class);
        TableInfoHelper.initTableInfo(assistant, DocumentEntity.class);
    }

    private DocumentUploadSessionEntity session() {
        var s = new DocumentUploadSessionEntity();
        s.setUploadId("task");
        s.setGroupId(1L);
        s.setUploaderUserId(2L);
        s.setStatus("UPLOADING");
        s.setStorageBucket("bucket");
        s.setExpiresAt(LocalDateTime.now().plusHours(1));
        s.setFileSize(3L);
        s.setFileHash(HASH);
        s.setFileName("abc.txt");
        s.setFileExt("txt");
        s.setChunkSize(8L << 20);
        s.setChunkCount(1);
        return s;
    }

    private void owner() {
        when(groups.requireGroupOwner(1L)).thenReturn(new CurrentUserService.CurrentUser(2L, "owner", "USER"));
    }

    private void savedChunk() {
        var chunk = new DocumentUploadChunkEntity();
        chunk.setChunkIndex(0);
        chunk.setStorageObjectKey(KEY);
        when(chunks.selectByUploadId("task")).thenReturn(List.of(chunk));
    }

    private void canComplete() {
        owner();
        savedChunk();
        when(sessions.lockForCompletion("task")).thenReturn(session());
        when(sessions.update(isNull(), any())).thenReturn(1);
    }

    @Test
    void resumesUsingStoredChunkSizeAndIndexes() {
        owner();
        savedChunk();
        when(sessions.selectLatestReusableSession(eq(1L), eq(2L), eq(HASH), any())).thenReturn(session());
        var response = service.initUpload(null, new UploadInitRequest(
                1L, "abc.txt", 3L, "text/plain", HASH, 6L << 20, 1));
        assertThat(response.chunkSize()).isEqualTo(8L << 20);
        assertThat(response.uploadedChunks()).containsExactly(0);
        verifyNoInteractions(storage);
    }

    @Test
    void rejectsTruncatedChunkAndIncorrectHashBeforeStorage() {
        owner();
        when(sessions.lockForChunk("task")).thenReturn(session());
        for (String bytes : List.of("ab", "xyz")) {
            var request = new UploadChunkRequest("task", 0, HASH, new MockMultipartFile("chunk", bytes.getBytes()));
            assertThatThrownBy(() -> service.uploadChunk(null, request)).isInstanceOf(BusinessException.class);
        }
        verifyNoInteractions(storage, chunks);
    }

    @Test
    void doesNotOverwriteConflictingChunk() {
        owner();
        when(sessions.lockForChunk("task")).thenReturn(session());
        when(chunks.upsert(any())).thenReturn(0);
        var request = new UploadChunkRequest("task", 0, HASH, new MockMultipartFile("chunk", "abc".getBytes()));
        assertThatThrownBy(() -> service.uploadChunk(null, request)).hasMessageContaining("内容不一致");
        verifyNoInteractions(storage);
    }

    @Test
    void refusesCorruptMergedFileBeforeIngestion() {
        canComplete();
        when(storage.getObject(eq("bucket"), anyString())).thenReturn(new ByteArrayInputStream("xyz".getBytes()));
        assertThatThrownBy(() -> service.completeUpload(null, "task")).hasMessageContaining("完整文件校验失败");
        verify(storage).deleteObject(eq("bucket"), startsWith("groups/1/users/2/"));
        verifyNoInteractions(documents, events);
    }

    @Test
    void preservesSourceChunksOnTemporaryFailure() {
        canComplete();
        doThrow(new BusinessException("temporary")).when(storage).composeObject(any(), any(), any(), any());
        assertThatThrownBy(() -> service.completeUpload(null, "task")).hasMessage("temporary");
        verify(storage, never()).deleteObject(any(), startsWith("uploads/"));
        verifyNoInteractions(documents, events);
    }

    @Test
    void repeatedCompletionReturnsOriginalIdWithoutReingestion() {
        owner();
        var s = session();
        s.setStatus("COMPLETED");
        s.setMergedObjectKey("groups/1/users/2/abc.txt");
        when(sessions.lockForCompletion("task")).thenReturn(s);
        var document = new DocumentEntity();
        document.setId(13L);
        when(documents.selectOne(any())).thenReturn(document);
        assertThat(service.completeUpload(null, "task")).isEqualTo(13L);
        verifyNoInteractions(storage, chunks, events);
    }

    @Test
    void skipsBusySessionAndRetainsMetadataUntilCleanupSucceeds() {
        var job = new UploadChunkCleanup(sessions, chunks, storage, null);
        var now = LocalDateTime.now();
        var s = session();
        s.setStatus("COMPLETED");
        when(sessions.lockForCleanup("task", now)).thenReturn(null, s, s);
        job.cleanSession("task", now);
        verifyNoInteractions(storage, chunks);
        savedChunk();
        doThrow(new BusinessException("temporary")).doNothing().when(storage).deleteObject("bucket", KEY);
        job.cleanSession("task", now);
        verify(chunks, never()).delete(any(Wrapper.class));
        job.cleanSession("task", now);
        verify(chunks).delete(any(Wrapper.class));
        verify(storage, times(2)).deleteObject("bucket", KEY);
        verifyNoMoreInteractions(storage);
    }
}
