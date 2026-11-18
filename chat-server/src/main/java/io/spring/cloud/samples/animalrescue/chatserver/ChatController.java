package io.spring.cloud.samples.animalrescue.chatserver;

import reactor.core.publisher.Flux;

import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class ChatController {

	private final ChatService chatService;

	public ChatController(ChatService chatService) {
		this.chatService = chatService;
	}

	@PostMapping(value = "/chat", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
	public Flux<String> chat(
			@RequestBody ChatRequest request,
			@RequestHeader(name = "X-User-Name", required = false) String claimUsername,
			@RequestHeader(name = "X-User-Sub", required = false) String claimSubject,
			@CookieValue(name = "SESSION", required = false) String sessionCookie
	) {
		return chatService.chat(request.message(), request.history(), claimedUser(claimUsername, claimSubject), sessionCookie);
	}

	/**
	 * The gateway's ClaimHeader filter forwards {@code user_name} as X-User-Name and {@code sub} as X-User-Sub.
	 * Some identity providers (e.g. the Local Authorization Server) issue no {@code user_name} claim, so fall back
	 * to the subject, exactly like the backend does.
	 */
	static String claimedUser(String username, String subject) {
		if (username != null && !username.isBlank()) {
			return username;
		}
		return (subject != null && !subject.isBlank()) ? subject : null;
	}

}
