package com.gmart;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gmart.security.JwtTokenProvider;
import com.gmart.security.Roles;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Product image upload & public serving tests (h2, no Docker). */
@SpringBootTest(properties = "gmart.seed.demo-data=false")
@AutoConfigureMockMvc
@ActiveProfiles("h2")
class ProductImageUploadTest {

    @TempDir
    static Path tempUploadsDir;

    @DynamicPropertySource
    static void uploadsProps(DynamicPropertyRegistry registry) {
        registry.add("gmart.uploads.dir", () -> tempUploadsDir.toString());
    }

    @Autowired MockMvc mvc;
    @Autowired JwtTokenProvider jwt;
    @Autowired ObjectMapper objectMapper;

    // Minimal valid 1x1 PNG header + body bytes
    private static final byte[] PNG_BYTES = new byte[]{
            (byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
            0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52,
            0x00, 0x00, 0x00, 0x01, 0x00, 0x00, 0x00, 0x01,
            0x08, 0x06, 0x00, 0x00, 0x00, 0x1F, 0x15, (byte) 0xC4, (byte) 0x89
    };

    private String bearer(String username, String role, Integer storeId) {
        return "Bearer " + jwt.generateToken(username, role, storeId);
    }

    @Test
    void storeOwnerCanUploadAndAnyoneCanFetchImage() throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", "apple.png", "image/png", PNG_BYTES);

        MvcResult upload = mvc.perform(multipart("/products/images")
                        .file(file)
                        .header("Authorization", bearer("owner1", Roles.STORE_OWNER, 1)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.url").exists())
                .andReturn();

        JsonNode data = objectMapper.readTree(upload.getResponse().getContentAsString()).get("data");
        String filename = data.get("filename").asText();
        String url = data.get("url").asText();
        assertThat(url).isEqualTo("/api/products/images/" + filename);

        // Public GET without Authorization header
        mvc.perform(get("/products/images/" + filename))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.IMAGE_PNG))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(content().bytes(PNG_BYTES));
    }

    @Test
    void customerCannotUploadImage() throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", "apple.png", "image/png", PNG_BYTES);
        mvc.perform(multipart("/products/images")
                        .file(file)
                        .header("Authorization", bearer("cust1", Roles.CUSTOMER, null)))
                .andExpect(status().isForbidden());
    }

    @Test
    void rejectsSpoofedNonImageAndSvg() throws Exception {
        String owner = bearer("owner1", Roles.STORE_OWNER, 1);

        MockMultipartFile fakePng = new MockMultipartFile(
                "file", "evil.png", "image/png", "<script>alert(1)</script>".getBytes());
        mvc.perform(multipart("/products/images").file(fakePng).header("Authorization", owner))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Only JPG, PNG, WebP, or GIF images are supported"));

        MockMultipartFile svg = new MockMultipartFile(
                "file", "icon.svg", "image/svg+xml", "<svg xmlns='http://www.w3.org/2000/svg'></svg>".getBytes());
        mvc.perform(multipart("/products/images").file(svg).header("Authorization", owner))
                .andExpect(status().isBadRequest());
    }

    @Test
    void rejectsInvalidImageFilename() throws Exception {
        mvc.perform(get("/products/images/not-a-valid-name.png"))
                .andExpect(status().isNotFound());
    }
}
