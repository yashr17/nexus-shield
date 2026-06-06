package com.nexus.shield.common;

/**
 * Identifies each stage of the nexus-shield filter chain in execution order (outermost to innermost).
 * Written to the {@link ShieldContext#FILTER_STAGE_KEY} servlet attribute by whichever filter
 * last acted on the request, allowing {@code AuditFilter} to report exactly where processing stopped.
 */
public enum FilterStage {

	/**
	 * Builds and stores request {@code ShieldContext}, and enforces early header checks.
	 */
	SHIELD_CONTEXT_FILTER,
	/**
	 * Resolves key material and derives directional request/response keys.
	 */
	KEY_RESOLUTION_FILTER,
	/**
	 * Verifies optional request signature before payload decryption.
	 */
	SIGNATURE_VERIFICATION_FILTER,
	/**
	 * Decrypts inbound payload and exposes plaintext request content.
	 */
	DECRYPTION_FILTER,
	/**
	 * Encrypts outbound response payload and sets shielding response headers.
	 */
	ENCRYPTION_FILTER,
	/**
	 * Emits audit event after request processing, regardless of outcome.
	 */
	AUDIT_FILTER
}
