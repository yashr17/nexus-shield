package com.nexus.shield.common;

import java.time.Instant;

/**
 * Per-request mutable state container populated by the shield filter chain.
 * Stored as a servlet attribute under {@link #ATTRIBUTE_KEY} by {@code ShieldContextFilter}
 * and read/written by downstream filters to pass cryptographic material between stages.
 * Never shared across requests.
 */
public class ShieldContext {

    /** Servlet attribute key used to store and retrieve the {@code ShieldContext} for the current request. */
    public static final String ATTRIBUTE_KEY = "SHIELD_CONTEXT";
    /** Servlet attribute key for the {@link ShieldOutcome} written by the filter that terminates the request. */
    public static final String OUTCOME_KEY = "SHIELD_OUTCOME";

    /** Servlet attribute key for the {@link FilterStage} identifying the last filter that acted on this request. */
    public static final String FILTER_STAGE_KEY = "SHIELD_FILTER_STAGE";

    private String requestId;
    private byte[] requestKey;
    private byte[] responseKey;
    private byte[] requestIv;
    private byte[] responseIv;
    private byte[] cipherBody;
    private String keyId;
    private String algorithm;
    private String version;
    private Instant requestReceivedAt;
    private String contentType;

    public String getRequestId() {
        return requestId;
    }

    public void setRequestId(String requestId) {
        this.requestId = requestId;
    }

    public byte[] getRequestKey() {
        return requestKey;
    }

    public void setRequestKey(byte[] requestKey) {
        this.requestKey = requestKey;
    }

    public byte[] getResponseKey() {
        return responseKey;
    }

    public void setResponseKey(byte[] responseKey) {
        this.responseKey = responseKey;
    }

    public byte[] getRequestIv() {
        return requestIv;
    }

    public void setRequestIv(byte[] requestIv) {
        this.requestIv = requestIv;
    }

    public byte[] getResponseIv() {
        return responseIv;
    }

    public void setResponseIv(byte[] responseIv) {
        this.responseIv = responseIv;
    }

    public byte[] getCipherBody() {
        return cipherBody;
    }

    public void setCipherBody(byte[] cipherBody) {
        this.cipherBody = cipherBody;
    }

    public String getKeyId() {
        return keyId;
    }

    public void setKeyId(String keyId) {
        this.keyId = keyId;
    }

    public String getAlgorithm() {
        return algorithm;
    }

    public void setAlgorithm(String algorithm) {
        this.algorithm = algorithm;
    }

    public String getVersion() {
        return version;
    }

    public void setVersion(String version) {
        this.version = version;
    }

    public Instant getRequestReceivedAt() {
        return requestReceivedAt;
    }

    public void setRequestReceivedAt(Instant requestReceivedAt) {
        this.requestReceivedAt = requestReceivedAt;
    }

    public String getContentType() {
        return contentType;
    }

    public void setContentType(String contentType) {
        this.contentType = contentType;
    }

    @Override
    public String toString() {
        return "ShieldContext{requestId='" + requestId + "', keyId='" + keyId +
                "', algorithm='" + algorithm + "', version='" + version + "'}";
    }
}
