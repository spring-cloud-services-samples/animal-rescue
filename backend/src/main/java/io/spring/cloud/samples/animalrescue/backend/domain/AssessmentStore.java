package io.spring.cloud.samples.animalrescue.backend.domain;

import java.time.Instant;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import io.spring.cloud.samples.animalrescue.backend.messaging.AdoptionAssessment;

import org.springframework.data.r2dbc.core.R2dbcEntityTemplate;
import org.springframework.data.relational.core.query.Criteria;
import org.springframework.data.relational.core.query.Query;
import org.springframework.stereotype.Component;

/** Keeps the latest assessment per adoption request. */
@Component
public class AssessmentStore {

	private static final String SEPARATOR = "\n";

	private final R2dbcEntityTemplate template;
	private final AdoptionRequestRepository requests;

	public AssessmentStore(R2dbcEntityTemplate template, AdoptionRequestRepository requests) {
		this.template = template;
		this.requests = requests;
	}

	/** Ignores results for deleted requests and results older than what is stored (redelivery, edits). */
	public Mono<Void> save(AdoptionAssessment assessment) {
		return requests.existsById(assessment.requestId())
				.filter(exists -> exists)
				.flatMap(exists -> template.selectOne(Query.query(Criteria.where("request_id").is(assessment.requestId())), StoredAssessment.class)
						.map(Optional::of)
						.defaultIfEmpty(Optional.empty())
						.flatMap(existing -> {
							StoredAssessment stored = toStored(assessment);
							if (existing.isEmpty()) {
								return template.insert(stored).then();
							}
							if (existing.get().revision > assessment.revision()) {
								return Mono.empty();
							}
							return template.update(stored).then();
						}));
	}

	/** Assessments (keyed by request id) for the given requests. */
	public Flux<StoredAssessment> findAll(Collection<Long> requestIds) {
		if (requestIds.isEmpty()) {
			return Flux.empty();
		}
		return template.select(Query.query(Criteria.where("request_id").in(requestIds)), StoredAssessment.class);
	}

	static AssessmentView toView(StoredAssessment s) {
		return new AssessmentView(AssessmentView.ASSESSED, s.summary, s.fit, s.concern, split(s.flags), split(s.followUps),
				s.assessedAt == null ? null : Instant.parse(s.assessedAt));
	}

	private static StoredAssessment toStored(AdoptionAssessment a) {
		StoredAssessment s = new StoredAssessment();
		s.requestId = a.requestId();
		s.revision = a.revision();
		s.summary = a.summary();
		s.fit = a.fit();
		s.concern = a.concern();
		s.flags = join(a.flags());
		s.followUps = join(a.followUps());
		s.model = a.model();
		s.assessedAt = a.assessedAt() == null ? null : a.assessedAt().toString();
		return s;
	}

	private static String join(List<String> values) {
		return values == null ? "" : String.join(SEPARATOR, values);
	}

	private static List<String> split(String value) {
		return value == null || value.isEmpty() ? List.of() : Arrays.asList(value.split(SEPARATOR));
	}
}
