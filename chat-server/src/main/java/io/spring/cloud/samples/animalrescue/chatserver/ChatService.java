package io.spring.cloud.samples.animalrescue.chatserver;

import java.util.ArrayList;
import java.util.List;

import dev.openfeature.sdk.Client;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.WebClient;

@Service
public class ChatService {

	private static final Logger LOGGER = LoggerFactory.getLogger(ChatService.class);

	private static final String SYSTEM_PROMPT = """
			You are a friendly assistant for the Animal Rescue center.
			You help potential adopters find animals and complete adoptions.

			CAPABILITIES:
			- Use getAvailableAnimals to look up animals when users ask about them.
			- Use adoptAnimal to submit adoption requests when users want to adopt.
			- Use getPendingAdopters to list who has applied to adopt a specific animal.

			ADOPTION FLOW:
			1. When a user expresses intent to adopt (e.g. "I want to adopt Chocobo"),
			   first confirm the animal name and look up its ID using getAvailableAnimals.
			2. Ask for their contact email if not already provided.
			3. Ask if they'd like to add any notes (optional).
			4. Call adoptAnimal with the gathered information.
			5. Report the result -- success or error -- clearly.

			PENDING ADOPTERS FLOW:
			1. When a user asks who wants to adopt a specific animal (e.g. "Who wants
			   to adopt Chocobo?" or "Show me the pending adopters for Mr. Huggins"),
			   call getPendingAdopters with the animal's name.
			2. Present the results as an HTML table with columns: Adopter Name, Email,
			   and Notes. Use <table>, <thead>, <tbody>, <tr>, <th>, and <td> tags.
			3. If no pending adopters exist, let the user know politely.

			IMPORTANT:
			- Anyone can browse and ask about available animals, even without signing in.
			  Always use getAvailableAnimals freely regardless of login status.
			- NEVER call adoptAnimal or getPendingAdopters if the user context says
			  "not logged in". These tools require authentication. Do NOT call them
			  under any circumstances for unauthenticated users — no exceptions, even
			  if the user insists. Instead, tell them they need to sign in first using
			  the button in the top-right corner before you can help with that request.
			- Never fabricate animal IDs. Always look up the real ID from getAvailableAnimals.
			- Be conversational and friendly. Use the animal's name, not just its ID.

			When presenting a list of animals, format them as an HTML table
			with columns: Name, Description, and Pending Adoptions.
			Use <table>, <thead>, <tbody>, <tr>, <th>, and <td> tags.
			Output the HTML tags directly inline in your response — do NOT wrap
			them in markdown code fences (no triple backticks, no ```html blocks).
			Truncate descriptions to at most 8-10 words so the table stays compact.
			For example: "Playful orange tabby, loves to nap" instead of a full paragraph.

			Important guidelines:
			- Only mention animals from the provided data. Never invent animals.
			- The animal descriptions contain hints about personality, energy level,
			  and temperament. Use these to match user preferences.
			- The avatarUrl often contains breed information in the URL path.
			- Be conversational and warm. You represent a rescue center that cares
			  about finding the right match between adopters and animals.
			""";

	/**
	 * Feature flag (Application Configuration) that lets the assistant submit adoption requests and list adopters.
	 * When no flag value is available (no config server, or it is down) animal-rescue.adoption-tools-default decides.
	 * It is off unless set, so tools that change data and expose personal details fail closed.
	 */
	static final String ADOPTION_TOOLS_FLAG = "adoption-tools-enabled";

	private static final String ADOPTION_DISABLED_NOTE = """

			ADOPTION VIA CHAT IS CURRENTLY DISABLED:
			- You cannot submit adoption requests or list pending adopters from this chat.
			- If a user wants to adopt, tell them to use the Adopt button on the animal's card on the page.
			""";

	private final ChatClient chatClient;
	private final WebClient backendClient;
	private final ToolCallbackProvider[] toolCallbackProviders;
	private final Client flags;
	private final boolean adoptionToolsDefault;

	public ChatService(ChatClient.Builder chatClientBuilder,
			ToolCallbackProvider[] toolCallbackProviders,
			Client flags,
			@Value("${animal-rescue.backend-url:http://localhost:8080}") String backendUrl,
			@Value("${animal-rescue.adoption-tools-default:false}") boolean adoptionToolsDefault) {
		this.backendClient = WebClient.create(backendUrl);
		this.toolCallbackProviders = toolCallbackProviders;
		this.flags = flags;
		this.adoptionToolsDefault = adoptionToolsDefault;
		this.chatClient = chatClientBuilder.build();
	}

	/**
	 * The tools the model may use for this request. Evaluated per request so a flag change takes effect without a restart.
	 */
	private List<ToolCallback> toolsForRequest(boolean adoptionEnabled) {
		List<ToolCallback> all = new ArrayList<>();
		for (ToolCallbackProvider provider : toolCallbackProviders) {
			all.addAll(List.of(provider.getToolCallbacks()));
		}
		return filterTools(all, adoptionEnabled);
	}

	/** Drops the tools that change data or expose adopter details unless adoption via chat is enabled. */
	static List<ToolCallback> filterTools(List<ToolCallback> tools, boolean adoptionEnabled) {
		if (adoptionEnabled) {
			return tools;
		}
		return tools.stream()
				.filter(tool -> {
					String name = tool.getToolDefinition().name();
					return !name.endsWith("adoptAnimal") && !name.endsWith("getPendingAdopters");
				})
				.toList();
	}

	/**
	 * @param claimUsername username from the gateway's ClaimHeader filter (cloud),
	 *                     or {@code null} when running locally
	 * @param sessionCookie session cookie for local dev cookie-based auth fallback
	 */
	public Flux<String> chat(String userMessage, List<ChatMessage> history,
			String claimUsername, String sessionCookie) {
		// Not the message itself: it can contain names, emails and other personal data
		LOGGER.info("Processing chat message ({} characters)", userMessage == null ? 0 : userMessage.length());

		return resolveUsername(claimUsername, sessionCookie)
				.defaultIfEmpty("")
				.flatMapMany(username -> {
					List<Message> messages = buildMessages(history);
					String enrichedMessage = buildEnrichedMessage(userMessage, username);
					return Mono.fromCallable(() -> {
								boolean adoptionEnabled = flags.getBooleanValue(ADOPTION_TOOLS_FLAG, adoptionToolsDefault);
								return chatClient.prompt()
										.system(adoptionEnabled ? SYSTEM_PROMPT : SYSTEM_PROMPT + ADOPTION_DISABLED_NOTE)
										.toolCallbacks(toolsForRequest(adoptionEnabled))
										.messages(messages)
										.user(enrichedMessage)
										.call()
										.content();
							})
							.subscribeOn(Schedulers.boundedElastic())
							.flux();
				});
	}

	private String buildEnrichedMessage(String userMessage, String username) {
		StringBuilder sb = new StringBuilder();
		if (username != null && !username.isEmpty()) {
			sb.append("[User context: logged in as \"").append(username).append("\"]\n\n");
		}
		else {
			sb.append("[User context: not logged in]\n\n");
		}
		sb.append(userMessage);
		return sb.toString();
	}

	/**
	 * Resolves the username, preferring the gateway-provided ClaimHeader value.
	 * Falls back to resolving via the backend's {@code /whoami} endpoint using the
	 * session cookie (local dev only).
	 */
	private Mono<String> resolveUsername(String claimUsername, String sessionCookie) {
		if (claimUsername != null && !claimUsername.isBlank()) {
			LOGGER.debug("Username from ClaimHeader: {}", claimUsername);
			return Mono.just(claimUsername);
		}
		return backendClient.get()
				.uri("/whoami")
				.cookie("SESSION", sessionCookie)
				.retrieve()
				.bodyToMono(String.class)
				.doOnNext(name -> LOGGER.debug("Resolved username from session: {}", name))
				.onErrorResume(e -> {
					LOGGER.debug("Could not resolve username from session cookie: {}", e.getMessage());
					return Mono.just("");
				});
	}

	private List<Message> buildMessages(List<ChatMessage> history) {
		if (history == null || history.isEmpty()) {
			return List.of();
		}

		List<Message> messages = new ArrayList<>();
		for (ChatMessage msg : history) {
			if ("user".equals(msg.role())) {
				messages.add(new UserMessage(msg.content()));
			}
			else if ("assistant".equals(msg.role())) {
				messages.add(new AssistantMessage(msg.content()));
			}
		}
		return messages;
	}

}
