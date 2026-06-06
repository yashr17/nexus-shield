package com.nexus.shield.core.wrapper;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;

import jakarta.servlet.ServletOutputStream;
import jakarta.servlet.WriteListener;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpServletResponseWrapper;

/**
 * {@link HttpServletResponseWrapper} that buffers the response body written by the downstream handler
 * so {@code EncryptionFilter} can encrypt it before sending it to the client.
 * Both {@code PrintWriter} and {@code ServletOutputStream} paths are captured into a single
 * {@link ByteArrayOutputStream}. The original content-type set by the handler is preserved
 * and available via {@link #getCapturedContentType()} so it can be echoed in the shield response headers.
 * Content-length headers are suppressed because the encrypted body length differs from the original.
 */
public class CapturedResponseWrapper extends HttpServletResponseWrapper {

    private final ByteArrayOutputStream capture;
    private PrintWriter writer;
    private ServletOutputStream outputStream;
    private String capturedContentType;

    public CapturedResponseWrapper(HttpServletResponse response) {
        super(response);
        this.capture = new ByteArrayOutputStream();
    }

    @Override
    public PrintWriter getWriter() throws IOException {
        if (writer == null) {
            writer = new PrintWriter(new OutputStreamWriter(capture, StandardCharsets.UTF_8));
        }
        return writer;
    }

    @Override
    public ServletOutputStream getOutputStream() {
        if (outputStream == null) {
            outputStream = new ServletOutputStream() {
                @Override
                public void write(int b) {
                    capture.write(b);
                }

                @Override
                public boolean isReady() {
                    return true;
                }

                @Override
                public void setWriteListener(WriteListener writeListener) {
                    // No-op for this implementation
                }
            };
        }
        return outputStream;
    }

    public byte[] getCapturedBody() throws IOException {
        if (writer != null) {
            writer.flush();
        }
        return capture.toByteArray();
    }

    public String getCapturedContentType() {
        return this.capturedContentType;
    }

    @Override
    public String getContentType() {
        return this.capturedContentType;
    }

    @Override
    public void flushBuffer() {
    }

    @Override
    public void setContentLength(int len) {
    }

    @Override
    public void setContentLengthLong(long len) {
    }

    @Override
    public void setContentType(String type) {
        this.capturedContentType = type;
    }

    @Override
    public void setHeader(String name, String value) {
        if ("Content-Type".equalsIgnoreCase(name)) {
            this.capturedContentType = value;
        } else {
            super.setHeader(name, value);
        }
    }

    @Override
    public void addHeader(String name, String value) {
        if ("Content-Type".equalsIgnoreCase(name)) {
            this.capturedContentType = value;
        } else {
            super.addHeader(name, value);
        }
    }
}
