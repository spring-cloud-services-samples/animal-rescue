package io.spring.cloud.samples.animalrescue.chatserver;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;

import static org.assertj.core.api.Assertions.assertThat;

class ChatServiceToolsTest {

	private static ToolCallback tool(String name) {
		ToolCallback callback = Mockito.mock(ToolCallback.class);
		Mockito.when(callback.getToolDefinition()).thenReturn(ToolDefinition.builder().name(name).description(name).inputSchema("{}").build());
		return callback;
	}

	private final List<ToolCallback> all = List.of(tool("getAvailableAnimals"), tool("adoptAnimal"), tool("getPendingAdopters"));

	@Test
	void keepsEveryToolWhenAdoptionViaChatIsEnabled() {
		assertThat(ChatService.filterTools(all, true)).hasSize(3);
	}

	@Test
	void keepsOnlyReadOnlyBrowsingWhenAdoptionViaChatIsDisabled() {
		assertThat(ChatService.filterTools(all, false))
				.extracting(t -> t.getToolDefinition().name())
				.containsExactly("getAvailableAnimals");
	}

	@Test
	void recognisesPrefixedToolNames() {
		List<ToolCallback> prefixed = List.of(tool("animal_rescue_backend_getAvailableAnimals"), tool("animal_rescue_backend_adoptAnimal"));

		assertThat(ChatService.filterTools(prefixed, false))
				.extracting(t -> t.getToolDefinition().name())
				.containsExactly("animal_rescue_backend_getAvailableAnimals");
	}

}
