package com.nexus.shield.core.filter;

import java.io.IOException;

import jakarta.servlet.http.HttpServletResponse;

/**
 * Package-private utility for writing shield error responses in a consistent JSON format.
 * All filter error paths delegate here to ensure a uniform {@code {"error":{"code":"..."}}} structure.
 */
final class FilterErrorWriter {

    private FilterErrorWriter() {}

    /**
     * Writes a JSON error response with the given HTTP status and error code.
     *
     * @param response the servlet response to write to
     * @param status   the HTTP status code to set
     * @param code     the error code string included in the JSON body
     */
    static void write(HttpServletResponse response, int status, String code) throws IOException {
        response.setStatus(status);
        response.setContentType("application/json");
        response.getWriter().write("{\"error\":{\"code\":\"" + code + "\"}}");
    }
}
