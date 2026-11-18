package io.spring.cloud.samples.animalrescue.chatserver;

import java.net.ConnectException;
import java.net.SocketTimeoutException;

import com.openai.errors.BadRequestException;
import com.openai.errors.OpenAIIoException;
import com.openai.errors.RateLimitException;
import com.openai.errors.UnauthorizedException;
import com.openai.core.http.Headers;
import com.openai.models.ErrorObject;
import org.junit.jupiter.api.Test;

import org.springframework.http.HttpStatus;

import static org.assertj.core.api.Assertions.assertThat;

class ChatExceptionHandlerTest {

	@Test
	void contextSizeExceededExplainsHowToFix() {
		var response = ChatExceptionHandler.describe(BadRequestException.builder()
				.headers(Headers.builder().build())
				.error(error("Context size has been exceeded."))
				.build());

		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_GATEWAY);
		assertThat(response.getBody()).containsEntry("error", "model_context_exceeded");
		assertThat(response.getBody().get("message")).contains("context");
	}

	@Test
	void readTimeoutPointsAtTimeoutSetting() {
		var response = ChatExceptionHandler.describe(new OpenAIIoException("Request failed", new SocketTimeoutException("Read timed out")));

		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.GATEWAY_TIMEOUT);
		assertThat(response.getBody()).containsEntry("error", "model_timeout");
		assertThat(response.getBody().get("message")).contains("OPENAI_TIMEOUT");
	}

	@Test
	void connectionFailureIsReportedAsUnreachable() {
		var response = ChatExceptionHandler.describe(new OpenAIIoException("Request failed", new ConnectException("refused")));

		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
		assertThat(response.getBody()).containsEntry("error", "model_unreachable");
	}

	@Test
	void rejectedCredentialsAreReported() {
		var response = ChatExceptionHandler.describe(UnauthorizedException.builder()
				.headers(Headers.builder().build()).error(error("nope")).build());

		assertThat(response.getBody()).containsEntry("error", "model_unauthorized");
	}

	@Test
	void upstreamRateLimitIsReportedAsBusy() {
		var response = ChatExceptionHandler.describe(RateLimitException.builder()
				.headers(Headers.builder().build()).error(error("slow down")).build());

		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
		assertThat(response.getBody()).containsEntry("error", "model_busy");
	}

	private static ErrorObject error(String message) {
		return ErrorObject.builder().message(message).type("error").param(java.util.Optional.empty()).code(java.util.Optional.empty()).build();
	}

}
