package com.nexus.shield.core.wrapper;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.io.IOException;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletResponse;

public class CapturedResponseWrapperTest {

    private final MockHttpServletResponse inner = new MockHttpServletResponse();
    private final CapturedResponseWrapper wrapper = new CapturedResponseWrapper(inner);

    @Test
    public void getOutputStreamCapturesBody() throws IOException {
        wrapper.getOutputStream().write("hello".getBytes(StandardCharsets.UTF_8));

        assertArrayEquals("hello".getBytes(StandardCharsets.UTF_8), wrapper.getCapturedBody());
    }

    @Test
    public void getOutputStreamReturnsSameInstance() throws IOException {
        assertSame(wrapper.getOutputStream(), wrapper.getOutputStream());
    }

    @Test
    public void getWriterCapturesBody() throws IOException {
        wrapper.getWriter().print("hello");

        assertArrayEquals("hello".getBytes(StandardCharsets.UTF_8), wrapper.getCapturedBody());
    }

    @Test
    public void getWriterReturnsSameInstance() throws IOException {
        PrintWriter w1 = wrapper.getWriter();
        PrintWriter w2 = wrapper.getWriter();

        assertSame(w1, w2);
    }

    @Test
    public void setContentTypeCapturesType() {
        wrapper.setContentType("application/json");

        assertEquals("application/json", wrapper.getCapturedContentType());
    }

    @Test
    public void setHeaderWithContentTypeCapturesType() {
        wrapper.setHeader("Content-Type", "application/xml");

        assertEquals("application/xml", wrapper.getCapturedContentType());
    }

    @Test
    public void setHeaderWithOtherNamePassesThrough() {
        wrapper.setHeader("X-Custom", "value");

        assertEquals("value", inner.getHeader("X-Custom"));
    }

    @Test
    public void addHeaderWithContentTypeCapturesType() {
        wrapper.addHeader("content-type", "text/plain");

        assertEquals("text/plain", wrapper.getCapturedContentType());
    }

    @Test
    public void addHeaderWithOtherNamePassesThrough() {
        wrapper.addHeader("X-Custom", "value");

        assertEquals("value", inner.getHeader("X-Custom"));
    }

    @Test
    public void getCapturedContentTypeIsNullByDefault() {
        assertNotNull(wrapper);
        assertEquals(null, wrapper.getCapturedContentType());
    }

    @Test
    public void setContentLengthIsNoOp() {
        assertDoesNotThrow(() -> wrapper.setContentLength(100));
    }

    @Test
    public void setContentLengthLongIsNoOp() {
        assertDoesNotThrow(() -> wrapper.setContentLengthLong(100L));
    }
}
