package com.gmart;

import com.jayway.jsonpath.JsonPath;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.mockito.ArgumentCaptor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Forgot password with production-like mail settings: link only by email, never in the response. */
@SpringBootTest(properties = {
        // Its own database: this test changes a demo password that other test classes log in with
        "spring.datasource.url=jdbc:h2:mem:gmart_user_reset_db;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE",
        "spring.mail.host=smtp.test",
        "gmart.mail.from=no-reply@gmart.test",
        "gmart.site-url=https://gmart.test",
        "gmart.auth.expose-reset-link=false"
})
@AutoConfigureMockMvc
@ActiveProfiles("h2")
class PasswordResetIntegrationTest {

    @Autowired MockMvc mvc;
    @MockBean JavaMailSender mailSender;

    private ResultActions postJson(String path, String json, String ip) throws Exception {
        return mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON)
                .header("X-Forwarded-For", ip).content(json));
    }

    @Test
    void emailedLinkResetsThePasswordAndResponseDoesNotRevealAccounts() throws Exception {
        when(mailSender.createMimeMessage()).thenReturn(new MimeMessage((Session) null));
        String known = postJson("/auth/forgot-password", "{\"identifier\":\"john_doe\"}", "198.51.100.50")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.debugResetLink").isEmpty())
                .andReturn().getResponse().getContentAsString();
        String unknown = postJson("/auth/forgot-password", "{\"identifier\":\"nobody_here\"}", "198.51.100.50")
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(JsonPath.<Object>read(known, "$.data")).isEqualTo(JsonPath.read(unknown, "$.data"));

        ArgumentCaptor<MimeMessage> mail = ArgumentCaptor.forClass(MimeMessage.class);
        verify(mailSender, timeout(5000)).send(mail.capture());
        mail.getValue().saveChanges();
        String text = com.gmart.service.PasswordResetMailerTest.part(mail.getValue(), "text/plain");
        assertThat(text).contains("https://gmart.test/reset-password#token=");
        String token = text.split("#token=")[1].split("\\s")[0];

        postJson("/auth/reset-password", "{\"token\":\"" + token + "\",\"newPassword\":\"brand-new-pass1\"}", "198.51.100.50")
                .andExpect(status().isOk());
        postJson("/auth/login", "{\"username\":\"john_doe\",\"password\":\"brand-new-pass1\"}", "198.51.100.50")
                .andExpect(status().isOk());
    }

    @Test
    void oneAccountCannotBeFloodedFromManyAddresses() throws Exception {
        for (int i = 1; i <= 5; i++) {
            postJson("/auth/forgot-password", "{\"identifier\":\"flood_target\"}", "203.0.113." + i)
                    .andExpect(status().isOk());
        }
        postJson("/auth/forgot-password", "{\"identifier\":\" Flood_Target \"}", "203.0.113.6")
                .andExpect(status().isTooManyRequests());
    }
}
