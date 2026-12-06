package com.garagemate.api.integration.cloudinary;

import com.cloudinary.Cloudinary;
import com.cloudinary.Uploader;
import com.cloudinary.utils.ObjectUtils;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;

/**
 * Unit tests for CloudinaryService — mocks the Cloudinary SDK's Uploader so
 * no live upload or real credentials are required.
 *
 * All tests are Mockito-only. No live Cloudinary upload was performed.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("CloudinaryService")
class CloudinaryServiceTest {

    @Mock private Cloudinary cloudinary;
    @Mock private Uploader   uploader;

    @InjectMocks private CloudinaryService svc;

    private static final String SECURE_URL =
            "https://res.cloudinary.com/testcloud/image/upload/v1712345678/garagemate/garages/abc123.jpg";

    @BeforeEach
    void setUp() {
        // no shared stubbing — each nested class stubs what it needs
    }

    /** Convenience for nested classes that need the uploader wired. */
    private void wireUploader() {
        given(cloudinary.uploader()).willReturn(uploader);
    }

    // ── upload ───────────────────────────────────────────────────────────────

    @Nested @DisplayName("upload")
    class Upload {

        @BeforeEach void wire() { wireUploader(); }

        @Test @DisplayName("successful upload returns secure URL from SDK response")
        void successfulUploadReturnsSecureUrl() throws Exception {
            MultipartFile file = new MockMultipartFile(
                    "image", "photo.jpg", "image/jpeg", new byte[]{1, 2, 3});

            Map<String, Object> sdkResult = new HashMap<>();
            sdkResult.put("secure_url", SECURE_URL);
            sdkResult.put("public_id", "garagemate/garages/abc123");
            given(uploader.upload(any(byte[].class), any(Map.class))).willReturn(sdkResult);

            String result = svc.upload(file, "garagemate/garages");

            assertThat(result).isEqualTo(SECURE_URL);
        }

        @Test @DisplayName("SDK is called with correct folder and image options")
        void sdkCalledWithOptions() throws Exception {
            MultipartFile file = new MockMultipartFile(
                    "image", "photo.png", "image/png", new byte[]{4, 5, 6});

            Map<String, Object> sdkResult = new HashMap<>();
            sdkResult.put("secure_url", SECURE_URL);
            given(uploader.upload(any(byte[].class), any(Map.class))).willReturn(sdkResult);

            svc.upload(file, "garagemate/avatars");

            verify(uploader).upload(any(byte[].class), argThat(opts -> {
                Map<?, ?> m = (Map<?, ?>) opts;
                return "garagemate/avatars".equals(m.get("folder"))
                        && "image".equals(m.get("resource_type"))
                        && "auto".equals(m.get("quality"))
                        && "auto".equals(m.get("fetch_format"));
            }));
        }

        @Test @DisplayName("SDK IOException propagates — caller handles as 500")
        void uploadFailurePropagates() throws Exception {
            MultipartFile file = new MockMultipartFile(
                    "image", "photo.jpg", "image/jpeg", new byte[]{1});

            given(uploader.upload(any(byte[].class), any(Map.class)))
                    .willThrow(new IOException("Cloudinary unavailable"));

            assertThatThrownBy(() -> svc.upload(file, "garagemate/garages"))
                    .isInstanceOf(IOException.class)
                    .hasMessageContaining("Cloudinary unavailable");
        }

        @Test @DisplayName("file bytes are passed to SDK unchanged")
        void fileBytesPassedThrough() throws Exception {
            byte[] content = new byte[]{9, 8, 7, 6};
            MultipartFile file = new MockMultipartFile(
                    "image", "photo.jpg", "image/jpeg", content);

            Map<String, Object> sdkResult = new HashMap<>();
            sdkResult.put("secure_url", SECURE_URL);
            given(uploader.upload(any(byte[].class), any(Map.class))).willReturn(sdkResult);

            svc.upload(file, "garagemate/garages");

            verify(uploader).upload(argThat(bytes ->
                    bytes instanceof byte[] ba && ba.length == content.length), any(Map.class));
        }
    }

    // ── delete ───────────────────────────────────────────────────────────────

    @Nested @DisplayName("delete")
    class Delete {

        @BeforeEach void wire() { wireUploader(); }

        @Test @DisplayName("successful destroy call does not throw")
        void successfulDelete() throws Exception {
            Map<String, Object> destroyResult = new HashMap<>();
            destroyResult.put("result", "ok");
            given(uploader.destroy(any(String.class), any(Map.class)))
                    .willReturn(destroyResult);

            assertThatCode(() -> svc.delete("garagemate/garages/abc123"))
                    .doesNotThrowAnyException();

            verify(uploader).destroy(eq("garagemate/garages/abc123"),
                    any(Map.class));
        }

        @Test @DisplayName("destroy IOException is swallowed — no exception to caller")
        void deleteFailureSwallowed() throws Exception {
            given(uploader.destroy(any(String.class), any(Map.class)))
                    .willThrow(new IOException("Network error"));

            // Must NOT throw — deletion failure must never break DB state flow
            assertThatCode(() -> svc.delete("garagemate/garages/missing"))
                    .doesNotThrowAnyException();
        }
    }

    // ── extractPublicId ──────────────────────────────────────────────────────

    @Nested @DisplayName("extractPublicId")
    class ExtractPublicId {

        @Test @DisplayName("extracts publicId from versioned secure URL with extension")
        void extractsFromVersionedUrl() {
            String publicId = svc.extractPublicId(SECURE_URL);
            assertThat(publicId).isEqualTo("garagemate/garages/abc123");
        }

        @Test @DisplayName("extracts publicId from URL without version segment")
        void extractsFromUnversionedUrl() {
            String url = "https://res.cloudinary.com/testcloud/image/upload/garagemate/avatars/pic.png";
            String publicId = svc.extractPublicId(url);
            assertThat(publicId).isEqualTo("garagemate/avatars/pic");
        }

        @Test @DisplayName("null URL returns null")
        void nullUrlReturnsNull() {
            assertThat(svc.extractPublicId(null)).isNull();
        }

        @Test @DisplayName("non-Cloudinary URL (no /upload/) returns null")
        void nonCloudinaryUrlReturnsNull() {
            String url = "https://example.com/some-image.jpg";
            assertThat(svc.extractPublicId(url)).isNull();
        }

        @Test @DisplayName("nested folder structure preserved")
        void nestedFoldersPreserved() {
            String url = "https://res.cloudinary.com/testcloud/image/upload/v123/garagemate/garages/sub/deep/img.webp";
            String publicId = svc.extractPublicId(url);
            assertThat(publicId).isEqualTo("garagemate/garages/sub/deep/img");
        }
    }

    // Integration helper: garage flow stores publicId alongside URL ─────────

    @Nested @DisplayName("Upload-then-extract flow (garage images)")
    class UploadThenExtract {

        @BeforeEach void wire() { wireUploader(); }

        @Test @DisplayName("publicId extracted from uploaded URL matches SDK public_id")
        void extractedMatchesSdk() throws Exception {
            MultipartFile file = new MockMultipartFile(
                    "image", "photo.jpg", "image/jpeg", new byte[]{1});

            Map<String, Object> sdkResult = new HashMap<>();
            sdkResult.put("secure_url", SECURE_URL);
            sdkResult.put("public_id", "garagemate/garages/abc123");
            given(uploader.upload(any(byte[].class), any(Map.class))).willReturn(sdkResult);

            String url = svc.upload(file, "garagemate/garages");
            String publicId = svc.extractPublicId(url);

            // extractPublicId derives the same publicId Cloudinary reported
            assertThat(publicId).isEqualTo("garagemate/garages/abc123");
        }
    }
}
