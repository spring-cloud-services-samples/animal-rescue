package io.spring.cloud.samples.animalrescue.chatserver;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ChatControllerTest {

	@Test
	void prefersUserNameHeader() {
		assertThat(ChatController.claimedUser("alice", "sub-123")).isEqualTo("alice");
	}

	@Test
	void fallsBackToSubjectWhenUserNameIsMissingOrBlank() {
		assertThat(ChatController.claimedUser(null, "user")).isEqualTo("user");
		assertThat(ChatController.claimedUser("  ", "user")).isEqualTo("user");
	}

	@Test
	void anonymousWhenNeitherHeaderIsPresent() {
		assertThat(ChatController.claimedUser(null, null)).isNull();
		assertThat(ChatController.claimedUser("", " ")).isNull();
	}

}
