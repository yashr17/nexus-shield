package com.nexus.shield.core.wrapper;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Enumeration;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import com.nexus.shield.common.ShieldContext;

public class DecryptedRequestWrapperTest {

    private static final byte[] BODY = "decrypted body".getBytes(StandardCharsets.UTF_8);

    private final MockHttpServletRequest inner = new MockHttpServletRequest();
    private final ShieldContext context = new ShieldContext();
    private DecryptedRequestWrapper wrapper;

    @BeforeEach
    public void setup() {
        context.setContentType("application/json");
        wrapper = new DecryptedRequestWrapper(inner, BODY, context);
    }

    @Test
    public void getInputStreamReturnsDecryptedBody() throws IOException {
        assertArrayEquals(BODY, wrapper.getInputStream().readAllBytes());
    }

    @Test
    public void inputStreamIsFinishedAfterReading() throws IOException {
        jakarta.servlet.ServletInputStream stream = wrapper.getInputStream();
        stream.readAllBytes();

        assertTrue(stream.isFinished());
    }

    @Test
    public void inputStreamIsReadyAlways() {
        assertTrue(wrapper.getInputStream().isReady());
    }

    @Test
    public void getReaderReturnsDecryptedBodyAsString() throws IOException {
        String content = new String(wrapper.getReader().lines()
                .reduce("", (a, b) -> a + b).getBytes(StandardCharsets.UTF_8), StandardCharsets.UTF_8);

        assertEquals(new String(BODY, StandardCharsets.UTF_8), content);
    }

    @Test
    public void getContentTypeReturnsContextType() {
        assertEquals("application/json", wrapper.getContentType());
    }

    @Test
    public void getHeaderForContentTypeReturnsContextType() {
        assertEquals("application/json", wrapper.getHeader("Content-Type"));
    }

    @Test
    public void getHeaderContentTypeCaseInsensitive() {
        assertEquals("application/json", wrapper.getHeader("content-type"));
    }

    @Test
    public void getHeaderForOtherNameDelegatesToRequest() {
        inner.addHeader("X-Custom", "custom-value");

        assertEquals("custom-value", wrapper.getHeader("X-Custom"));
    }

    @Test
    public void getHeadersForContentTypeReturnsSingleElement() {
        Enumeration<String> headers = wrapper.getHeaders("Content-Type");

        assertTrue(headers.hasMoreElements());
        assertEquals("application/json", headers.nextElement());
        assertFalse(headers.hasMoreElements());
    }

    @Test
    public void getHeadersForOtherNameDelegatesToRequest() {
        inner.addHeader("X-Custom", "custom-value");

        Enumeration<String> headers = wrapper.getHeaders("X-Custom");

        assertTrue(headers.hasMoreElements());
        assertEquals("custom-value", headers.nextElement());
    }
}
