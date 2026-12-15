package io.spring.cloud.samples.animalrescue.backend.domain;

import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Table;

// Upper case: H2 folds unquoted names to upper case and Spring Data quotes names given explicitly
@Table("ADOPTION_ASSESSMENT")
class StoredAssessment {
	@Id
	Long requestId;
	int revision;
	String summary;
	String fit;
	String concern;
	String flags;
	String followUps;
	String model;
	String assessedAt;
}
