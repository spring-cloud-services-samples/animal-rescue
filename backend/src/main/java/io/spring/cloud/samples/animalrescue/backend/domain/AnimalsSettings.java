package io.spring.cloud.samples.animalrescue.backend.domain;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.context.config.annotation.RefreshScope;
import org.springframework.stereotype.Component;

/**
 * Settings that can be changed at runtime from the config server ({@code animals.page-size}).
 * Rebuilt when the application is refreshed ({@code POST /actuator/refresh}).
 */
@Component
@RefreshScope
public class AnimalsSettings {

	static final int MAX_PAGE_SIZE = 50;

	private final int pageSize;

	public AnimalsSettings(@Value("${animals.page-size:3}") int pageSize) {
		this.pageSize = pageSize;
	}

	/** Page size to use when the request does not ask for one. */
	public int defaultPageSize() {
		return clamp(pageSize);
	}

	/** The requested page size, or the configured default; always between 1 and {@value #MAX_PAGE_SIZE}. */
	public int pageSize(Integer requested) {
		return requested == null ? defaultPageSize() : clamp(requested);
	}

	private static int clamp(int size) {
		return Math.max(1, Math.min(size, MAX_PAGE_SIZE));
	}

}
