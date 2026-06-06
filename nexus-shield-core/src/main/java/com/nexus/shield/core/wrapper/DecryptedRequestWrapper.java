package com.nexus.shield.core.wrapper;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Enumeration;

import com.nexus.shield.common.ShieldContext;

import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;

/**
 * {@link HttpServletRequestWrapper} that presents decrypted plaintext to downstream handlers.
 * Created by {@code DecryptionFilter} after AES-GCM decryption succeeds; replaces the original
 * request's input stream and content-type with the decrypted body and the original content-type
 * stored in {@link ShieldContext} (from the {@code X-Shield-Content-Type} header).
 */
public class DecryptedRequestWrapper extends HttpServletRequestWrapper {

    private final byte[] decryptedBody;
    private final ShieldContext shieldContext;

    public DecryptedRequestWrapper(HttpServletRequest request, byte[] decryptedBody, ShieldContext shieldContext) {
        super(request);
        this.decryptedBody = decryptedBody;
        this.shieldContext = shieldContext;
    }

    @Override
    public ServletInputStream getInputStream() {
        final ByteArrayInputStream inputStream = new ByteArrayInputStream(decryptedBody);
        return new ServletInputStream() {

            private boolean finished = false;
            
            @Override
            public boolean isFinished() {
                return finished;
            }

            @Override
            public boolean isReady() {
                return true;
            }

            @Override
            public void setReadListener(ReadListener readListener) {
                // No-op for this implementation
            }

            @Override
            public int read() throws IOException {
                int b = inputStream.read();
                if (b == -1) finished = true;
                return b;
            }
        };
    }

    @Override
    public int getContentLength() {
        return decryptedBody.length;
    }

    @Override
    public long getContentLengthLong() {
        return decryptedBody.length;
    }

    @Override
    public BufferedReader getReader() throws IOException {
        return new BufferedReader(new InputStreamReader(getInputStream(), StandardCharsets.UTF_8));
    }

    @Override
    public String getContentType() {
        return shieldContext.getContentType();
    }

    @Override
    public String getHeader(String name) {
        if ("Content-Type".equalsIgnoreCase(name)) {
            return shieldContext.getContentType();
        }
        return super.getHeader(name);
    }

    @Override
    public Enumeration<String> getHeaders(String name) {
        if ("Content-Type".equalsIgnoreCase(name)) {
            return Collections.enumeration(Collections.singletonList(shieldContext.getContentType()));
        }
        return super.getHeaders(name);
    }

}
