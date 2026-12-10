package io.spring.cloud.samples.animalrescue.backend.domain;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class AnimalsSettingsTest {

	@Test
	void usesTheConfiguredPageSizeWhenTheRequestDoesNotAskForOne() {
		assertThat(new AnimalsSettings(5).pageSize(null)).isEqualTo(5);
		assertThat(new AnimalsSettings(5).defaultPageSize()).isEqualTo(5);
	}

	@Test
	void honoursTheRequestedPageSize() {
		assertThat(new AnimalsSettings(5).pageSize(2)).isEqualTo(2);
	}

	@Test
	void keepsPageSizesWithinSaneBounds() {
		assertThat(new AnimalsSettings(3).pageSize(0)).isEqualTo(1);
		assertThat(new AnimalsSettings(3).pageSize(-4)).isEqualTo(1);
		assertThat(new AnimalsSettings(3).pageSize(10_000)).isEqualTo(AnimalsSettings.MAX_PAGE_SIZE);
		assertThat(new AnimalsSettings(0).defaultPageSize()).isEqualTo(1);
	}

}
