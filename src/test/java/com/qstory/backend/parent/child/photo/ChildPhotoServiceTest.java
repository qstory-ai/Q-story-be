package com.qstory.backend.parent.child.photo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.qstory.backend.common.error.ApiException;
import com.qstory.backend.identity.Role;
import com.qstory.backend.identity.security.CurrentUser;
import com.qstory.backend.parent.child.entity.Child;
import com.qstory.backend.parent.child.repository.ChildRepository;
import java.time.Instant;
import java.util.Base64;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/** 아이 프로필 사진(114). */
class ChildPhotoServiceTest {

    private final ChildRepository children = mock(ChildRepository.class);
    private final ChildPhotoRepository photos = mock(ChildPhotoRepository.class);
    private final ChildPhotoService service = new ChildPhotoService(children, photos);

    private final CurrentUser parent = new CurrentUser(UUID.randomUUID(), Role.PARENT, null, false, 0, Instant.now());
    private final UUID childId = UUID.randomUUID();
    private final Child child = Child.builder().id(childId).name("하늘").ageBand("6-7").avatarKey("a1")
            .createdAt(Instant.now()).updatedAt(Instant.now()).build();

    private static final byte[] JPEG = {(byte) 0xff, (byte) 0xd8, (byte) 0xff, (byte) 0xe0, 1, 2, 3};

    private static String dataUrl(String type, byte[] bytes) {
        return "data:" + type + ";base64," + Base64.getEncoder().encodeToString(bytes);
    }

    @Test
    void savesJpegAndMarksTheChild() {
        when(children.findByIdAndParent_Id(childId, parent.userId())).thenReturn(Optional.of(child));
        when(photos.findById(childId)).thenReturn(Optional.empty());

        service.put(parent, childId, dataUrl("image/jpeg", JPEG));

        ArgumentCaptor<ChildPhoto> saved = ArgumentCaptor.forClass(ChildPhoto.class);
        verify(photos).save(saved.capture());
        assertThat(saved.getValue().getChildId()).isEqualTo(childId);
        assertThat(saved.getValue().getContent()).isEqualTo(JPEG);
        assertThat(saved.getValue().getContentType()).isEqualTo("image/jpeg");
        assertThat(child.getPhotoUpdatedAt()).isNotNull();
    }

    @Test
    void rejectsBytesThatAreNotTheClaimedImage() {
        when(children.findByIdAndParent_Id(childId, parent.userId())).thenReturn(Optional.of(child));

        assertThatThrownBy(() -> service.put(parent, childId, dataUrl("image/png", JPEG))).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> service.put(parent, childId, "data:image/gif;base64,R0lGOD")).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> service.put(parent, childId, null)).isInstanceOf(ApiException.class);
        verify(photos, never()).save(any());
    }

    @Test
    void rejectsOversizedPhoto() {
        when(children.findByIdAndParent_Id(childId, parent.userId())).thenReturn(Optional.of(child));
        byte[] big = new byte[ChildPhotoService.MAX_BYTES + 1];
        System.arraycopy(JPEG, 0, big, 0, JPEG.length);

        assertThatThrownBy(() -> service.put(parent, childId, dataUrl("image/jpeg", big))).isInstanceOf(ApiException.class);
        verify(photos, never()).save(any());
    }

    @Test
    void otherParentsChildIsNotFound() {
        when(children.findByIdAndParent_Id(childId, parent.userId())).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.get(parent, childId)).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> service.put(parent, childId, dataUrl("image/jpeg", JPEG))).isInstanceOf(ApiException.class);
        verify(photos, never()).save(any());
    }

    @Test
    void getReturnsDataUrlAndDeleteClearsTheMark() {
        child.setPhotoUpdatedAt(Instant.now());
        when(children.findByIdAndParent_Id(childId, parent.userId())).thenReturn(Optional.of(child));
        ChildPhoto photo = new ChildPhoto(childId, JPEG, "image/jpeg", Instant.now());
        when(photos.findById(childId)).thenReturn(Optional.of(photo));
        when(photos.existsById(childId)).thenReturn(true);

        assertThat(service.get(parent, childId)).get().extracting(m -> m.get("dataUrl")).isEqualTo(dataUrl("image/jpeg", JPEG));

        service.delete(parent, childId);
        verify(photos).deleteById(childId);
        assertThat(child.getPhotoUpdatedAt()).isNull();
    }
}
