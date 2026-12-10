package io.spring.cloud.samples.animalrescue.backend.features;

import dev.openfeature.sdk.Client;
import io.swagger.v3.oas.annotations.Operation;
import reactor.core.publisher.Mono;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Feature flags the UI needs, served from the Application Configuration feature flags (OpenFeature).
 * Defaults apply when no config server is reachable, so the app behaves as it always did.
 */
@RestController
public class FeaturesController {

	static final String CHAT_ENABLED = "chat-enabled";

	private final Client flags;

	public FeaturesController(Client flags) {
		this.flags = flags;
	}

	@GetMapping(value = "/features", version = "1.0+")
	@Operation(
		summary = "Retrieve feature flags",
		description = "Retrieve the feature flags that control what the UI shows.",
		tags = {"features"}
	)
	public Mono<Features> features() {
		return Mono.fromSupplier(() -> new Features(flags.getBooleanValue(CHAT_ENABLED, true)));
	}

	public record Features(boolean chatEnabled) {
	}

}
