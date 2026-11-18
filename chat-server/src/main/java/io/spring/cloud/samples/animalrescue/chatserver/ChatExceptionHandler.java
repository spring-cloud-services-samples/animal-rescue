package io.spring.cloud.samples.animalrescue.chatserver;

import java.net.SocketTimeoutException;
import java.util.Map;

import com.openai.errors.OpenAIException;
import com.openai.errors.OpenAIIoException;
import com.openai.errors.OpenAIServiceException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Turns failures from the AI model server into an actionable JSON message
 * ({@code {"error": ..., "message": ...}}) instead of an opaque HTTP 500, so the chat UI can tell the
 * user what actually went wrong. Only curated text is returned; full details are logged.
 */
@RestControllerAdvice
public class ChatExceptionHandler {

	private static final Logger LOGGER = LoggerFactory.getLogger(ChatExceptionHandler.class);

	@ExceptionHandler(OpenAIException.class)
	public ResponseEntity<Map<String, String>> handleModelError(OpenAIException e) {
		LOGGER.error("AI model request failed", e);
		return describe(e);
	}

	static ResponseEntity<Map<String, String>> describe(OpenAIException e) {
		if (e instanceof OpenAIIoException) {
			if (hasCause(e, SocketTimeoutException.class)) {
				return response(HttpStatus.GATEWAY_TIMEOUT, "model_timeout",
						"The AI model did not respond in time. Slower models (for example reasoning models on local "
								+ "hardware) may need a longer timeout: set OPENAI_TIMEOUT (spring.ai.openai.timeout).");
			}
			return response(HttpStatus.SERVICE_UNAVAILABLE, "model_unreachable",
					"Could not reach the AI model server. Check that it is running and that OPENAI_BASE_URL is correct.");
		}
		if (e instanceof OpenAIServiceException service) {
			int status = service.statusCode();
			String detail = String.valueOf(e.getMessage()).toLowerCase();
			if (status == 400 && (detail.contains("context") || detail.contains("too long") || detail.contains("token"))) {
				return response(HttpStatus.BAD_GATEWAY, "model_context_exceeded",
						"The AI model's context window is too small for this conversation. Increase the model's "
								+ "context length (for LM Studio, reload the model with a larger Context Length) "
								+ "or start a new chat.");
			}
			if (status == 401 || status == 403) {
				return response(HttpStatus.BAD_GATEWAY, "model_unauthorized",
						"The AI model server rejected the credentials. Check OPENAI_API_KEY or the model service binding.");
			}
			if (status == 404) {
				return response(HttpStatus.BAD_GATEWAY, "model_not_found",
						"The AI model server does not have the requested model. Check OPENAI_MODEL and that the model is loaded.");
			}
			if (status == 429) {
				return response(HttpStatus.SERVICE_UNAVAILABLE, "model_busy",
						"The AI model is busy or rate limited. Please try again in a moment.");
			}
			return response(HttpStatus.BAD_GATEWAY, "model_error",
					"The AI model server returned an error (HTTP " + status + "). Please try again.");
		}
		return response(HttpStatus.BAD_GATEWAY, "model_error", "The AI model request failed. Please try again.");
	}

	private static boolean hasCause(Throwable t, Class<? extends Throwable> type) {
		for (Throwable c = t; c != null; c = c.getCause()) {
			if (type.isInstance(c)) {
				return true;
			}
		}
		return false;
	}

	private static ResponseEntity<Map<String, String>> response(HttpStatus status, String error, String message) {
		return ResponseEntity.status(status).body(Map.of("error", error, "message", message));
	}

}
