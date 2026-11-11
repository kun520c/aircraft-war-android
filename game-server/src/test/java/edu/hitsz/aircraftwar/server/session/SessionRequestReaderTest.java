package edu.hitsz.aircraftwar.server.session;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SessionRequestReaderTest {
    @Test
    void readsOnlyLimitPlusOneEvenWhenStreamNeverEnds() {
        class CountingStream extends InputStream {
            int reads;
            @Override
            public int read() {
                reads++;
                if (reads > 1025) {
                    throw new AssertionError("不能继续读取超限请求");
                }
                return ' ';
            }
        }
        var input = new CountingStream();
        assertThatThrownBy(() -> SessionRequestReader.readBody(input))
                .isInstanceOfSatisfying(SessionException.class,
                        error -> assertThat(error.error()).isEqualTo(SessionException.Error.REQUEST_TOO_LARGE));
        assertThat(input.reads).isEqualTo(1025);
    }

    @Test
    void doesNotTrustDeclaredContentLength() {
        var request = new MockHttpServletRequest() {
            @Override
            public int getContentLength() {
                return 1;
            }
            @Override
            public long getContentLengthLong() {
                return 1;
            }
        };
        request.setContentType("application/json");
        request.setContent(("{\"nickname\":\"A\"}" + " ".repeat(1009)).getBytes(StandardCharsets.UTF_8));
        assertThatThrownBy(() -> new SessionRequestReader().readNickname(request))
                .isInstanceOfSatisfying(SessionException.class,
                        error -> assertThat(error.error()).isEqualTo(SessionException.Error.REQUEST_TOO_LARGE));
    }

    @Test
    void convertsReadFailureToSafeErrorWithoutOriginalException() {
        var request = new MockHttpServletRequest() {
            @Override
            public jakarta.servlet.ServletInputStream getInputStream() {
                return new org.springframework.mock.web.DelegatingServletInputStream(new InputStream() {
                    @Override
                    public int read() throws IOException {
                        throw new IOException("sensitive-body-and-token");
                    }
                });
            }
        };
        assertThatThrownBy(() -> new SessionRequestReader().readNickname(request))
                .isInstanceOfSatisfying(SessionException.class, error -> {
                    assertThat(error.error()).isEqualTo(SessionException.Error.INVALID_REQUEST);
                    assertThat(error).hasNoCause().hasMessageNotContaining("sensitive-body-and-token");
                });
    }
}
