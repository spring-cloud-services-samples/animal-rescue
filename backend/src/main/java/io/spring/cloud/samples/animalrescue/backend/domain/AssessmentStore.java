package io.spring.cloud.samples.animalrescue.backend.domain;

import java.time.Instant;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import io.spring.cloud.samples.animalrescue.backend.messaging.AdoptionAssessment;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.r2dbc.core.R2dbcEntityTemplate;
import org.springframework.data.relational.core.query.Criteria;
import org.springframework.data.relational.core.query.Query;
import org.springframework.data.relational.core.query.Update;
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

	/**
	 * Ignores results for deleted requests and results older than what is stored (redelivery, edits). Model output is
	 * clamped to what the columns hold. Safe against two deliveries racing: the update only applies to an equal or
	 * older revision, and a duplicate-key error on insert falls back to that update.
	 */
	public Mono<Void> save(AdoptionAssessment assessment) {
		StoredAssessment stored = toStored(assessment);
		return requests.existsById(assessment.requestId())
				.filter(exists -> exists)
				.flatMap(exists -> upsert(stored, true));
	}

	private Mono<Void> upsert(StoredAssessment stored, boolean retry) {
		Query forRequest = Query.query(Criteria.where("request_id").is(stored.requestId));
		return template.update(StoredAssessment.class)
				.matching(Query.query(Criteria.where("request_id").is(stored.requestId).and("revision").lessThanOrEquals(stored.revision)))
				.apply(Update.update("revision", stored.revision).set("summary", stored.summary).set("fit", stored.fit)
						.set("concern", stored.concern).set("flags", stored.flags).set("followUps", stored.followUps)
						.set("model", stored.model).set("assessedAt", stored.assessedAt))
				.flatMap(updated -> updated > 0
						? Mono.<Void>empty()
						: template.exists(forRequest, StoredAssessment.class).flatMap(exists -> exists
								? Mono.<Void>empty() // what is stored is newer
								: template.insert(stored).then().onErrorResume(DataIntegrityViolationException.class,
										e -> retry ? upsert(stored, false) : Mono.error(e))));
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
		s.summary = clamp(a.summary(), 1000);
		s.fit = oneOf(a.fit(), "STRONG", "OK", "WEAK");
		s.concern = oneOf(a.concern(), "NONE", "LOW", "HIGH");
		s.flags = clamp(join(a.flags()), 2000);
		s.followUps = clamp(join(a.followUps()), 2000);
		s.model = clamp(a.model(), 100);
		s.assessedAt = a.assessedAt() == null ? null : a.assessedAt().toString();
		return s;
	}

	/** The model's words are not trusted to fit the column. */
	private static String clamp(String value, int max) {
		return value == null || value.length() <= max ? value : value.substring(0, max);
	}

	private static String oneOf(String value, String... allowed) {
		return value != null && Arrays.asList(allowed).contains(value) ? value : "UNKNOWN";
	}

	private static String join(List<String> values) {
		return values == null ? "" : String.join(SEPARATOR, values);
	}

	private static List<String> split(String value) {
		return value == null || value.isEmpty() ? List.of() : Arrays.asList(value.split(SEPARATOR));
	}
}
