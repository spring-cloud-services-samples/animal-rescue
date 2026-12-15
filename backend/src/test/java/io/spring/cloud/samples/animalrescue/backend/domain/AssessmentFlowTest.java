package io.spring.cloud.samples.animalrescue.backend.domain;

import java.time.Instant;
import java.util.List;

import dev.openfeature.sdk.Client;
import io.pivotal.cfenv.core.CfEnv;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Answers;

import io.spring.cloud.samples.animalrescue.backend.messaging.AdoptionAssessment;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cloud.stream.function.StreamBridge;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

// Own in-memory database: a second Spring context must not re-run schema.sql against the one other tests use
@SpringBootTest(properties = "spring.r2dbc.url=r2dbc:h2:mem:///assessment-flow;DB_CLOSE_DELAY=-1")
class AssessmentFlowTest {

	@Autowired
	private AdoptionRequestRepository requests;
	@Autowired
	private AdoptionRequestService service;
	@Autowired
	private AssessmentStore store;

	@MockitoBean
	private Client flags;
	@MockitoBean
	private StreamBridge streamBridge;
	@MockitoBean(answers = Answers.RETURNS_DEEP_STUBS)
	private CfEnv cfEnv;

	private AdoptionRequest request;

	@BeforeEach
	void setUp() {
		when(flags.getBooleanValue("adoption-assessment", false)).thenReturn(true);
		AdoptionRequest r = new AdoptionRequest();
		r.setAnimal(9L);
		r.setAdopterName("flow-test");
		r.setEmail("flow@email.com");
		r.setNotes("We have a fenced yard");
		request = requests.save(r).block();
	}

	private AdoptionAssessment result(long requestId, int revision, String fit) {
		return new AdoptionAssessment(requestId, revision, "summary", fit, "LOW", List.of("flag a", "flag b"),
				List.of("ask c"), "model", Instant.parse("2026-12-15T00:00:00Z"));
	}

	private AssessmentView assessmentOf(long id) {
		return service.findByAnimal(9L, true).filter(r -> r.getId().equals(id)).blockFirst().getAssessment();
	}

	@Test
	void isPendingUntilAnAssessmentArrivesThenShowsIt() {
		assertThat(assessmentOf(request.getId()).status()).isEqualTo("PENDING");

		store.save(result(request.getId(), 1, "STRONG")).block();

		AssessmentView view = assessmentOf(request.getId());
		assertThat(view.status()).isEqualTo("ASSESSED");
		assertThat(view.fit()).isEqualTo("STRONG");
		assertThat(view.flags()).containsExactly("flag a", "flag b");
		assertThat(view.followUps()).containsExactly("ask c");
		assertThat(view.assessedAt()).isEqualTo(Instant.parse("2026-12-15T00:00:00Z"));
	}

	@Test
	void anOlderRevisionDoesNotReplaceANewerAssessment() {
		store.save(result(request.getId(), 2, "WEAK")).block();
		store.save(result(request.getId(), 1, "STRONG")).block();

		request.setRevision(2);
		requests.save(request).block();

		assertThat(assessmentOf(request.getId()).fit()).isEqualTo("WEAK");
	}

	@Test
	void anAssessmentOfOldNotesIsPendingAfterTheNotesChange() {
		store.save(result(request.getId(), 1, "STRONG")).block();
		request.setRevision(2);
		requests.save(request).block();

		assertThat(assessmentOf(request.getId()).status()).isEqualTo("PENDING");
	}

	@Test
	void ignoresResultsForRequestsThatNoLongerExist() {
		store.save(result(987654L, 1, "STRONG")).block();

		assertThat(store.findAll(List.of(987654L)).collectList().block()).isEmpty();
	}

	@Test
	void showsNoAssessmentFieldWhenTheFlagIsOff() {
		when(flags.getBooleanValue("adoption-assessment", false)).thenReturn(false);

		assertThat(assessmentOf(request.getId())).isNull();
	}

	@Test
	void clampsOverlongModelTextAndUnknownLabels() {
		String longText = "x".repeat(5000);
		var tooBig = new AdoptionAssessment(request.getId(), 1, longText, "AMAZING", "sky-high", List.of(longText), List.of(longText),
				longText, Instant.parse("2026-12-15T00:00:00Z"));

		store.save(tooBig).block();

		AssessmentView view = assessmentOf(request.getId());
		assertThat(view.status()).isEqualTo("ASSESSED");
		assertThat(view.summary()).hasSize(1000);
		assertThat(view.fit()).isEqualTo("UNKNOWN");
		assertThat(view.concern()).isEqualTo("UNKNOWN");
		assertThat(view.flags().get(0)).hasSize(2000);
	}

	@Test
	void concurrentDeliveriesOfTheSameResultDoNotFail() {
		var results = java.util.stream.IntStream.range(0, 8)
				.mapToObj(i -> store.save(result(request.getId(), 1, "STRONG")).subscribeOn(reactor.core.scheduler.Schedulers.parallel()))
				.toList();

		reactor.core.publisher.Mono.when(results).block();

		assertThat(assessmentOf(request.getId()).fit()).isEqualTo("STRONG");
	}

	@Test
	void aNewerRevisionReplacesAnOlderOne() {
		store.save(result(request.getId(), 1, "WEAK")).block();
		store.save(result(request.getId(), 2, "STRONG")).block();
		request.setRevision(2);
		requests.save(request).block();

		assertThat(assessmentOf(request.getId()).fit()).isEqualTo("STRONG");
	}

	@Test
	void showsNoAssessmentUnlessTheCallerAsksForThem() {
		store.save(result(request.getId(), 1, "STRONG")).block();

		AdoptionRequest withoutAssessment = service.findByAnimal(9L, false)
				.filter(r -> r.getId().equals(request.getId())).blockFirst();

		assertThat(withoutAssessment.getAssessment()).isNull();
	}
}
