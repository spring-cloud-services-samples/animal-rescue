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
import org.springframework.http.MediaType;
import org.springframework.boot.webtestclient.autoconfigure.AutoConfigureWebTestClient;
import org.springframework.cloud.stream.function.StreamBridge;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.reactive.server.WebTestClient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

/** Assessments are internal notes about people: only animal rescue employees (alice) get them from GET /animals. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = "spring.r2dbc.url=r2dbc:h2:mem:///assessment-access;DB_CLOSE_DELAY=-1")
@AutoConfigureWebTestClient
class AssessmentAccessTest {

	private static final String SUMMARY = "assessment-summary-for-access-test";

	@Autowired
	private WebTestClient webTestClient;
	@Autowired
	private AdoptionRequestRepository requests;
	@Autowired
	private AssessmentStore store;

	@MockitoBean
	private Client flags;
	@MockitoBean
	private StreamBridge streamBridge;
	@MockitoBean(answers = Answers.RETURNS_DEEP_STUBS)
	private CfEnv cfEnv;

	@BeforeEach
	void setUp() {
		when(flags.getBooleanValue("adoption-assessment", false)).thenReturn(true);
		AdoptionRequest r = new AdoptionRequest();
		r.setAnimal(8L);
		r.setAdopterName("bob");
		r.setEmail("bob@email.com");
		r.setNotes("fenced yard");
		AdoptionRequest saved = requests.save(r).block();
		store.save(new AdoptionAssessment(saved.getId(), 1, SUMMARY, "STRONG", "NONE", List.of(), List.of(), "m", Instant.now())).block();
	}

	private String animalsAs(String version) {
		return webTestClient.get().uri("/animals?size=20").header("API-Version", version).exchange()
				.expectStatus().isOk().expectBody(String.class).returnResult().getResponseBody();
	}

	@Test
	@WithMockUser(username = "alice")
	void anEmployeeSeesAssessmentsInBothVersionsOfTheList() {
		assertThat(animalsAs("1.0")).contains(SUMMARY).contains("ASSESSED");
		assertThat(animalsAs("2.0")).contains(SUMMARY);
	}

	@Test
	@WithMockUser(username = "bob")
	void aPotentialAdopterNeverSeesAssessmentsNotEvenTheirOwn() {
		assertThat(animalsAs("1.0")).doesNotContain(SUMMARY).doesNotContain("ASSESSED").doesNotContain("PENDING");
		assertThat(animalsAs("2.0")).doesNotContain(SUMMARY);
	}

	@Test
	void anAnonymousVisitorNeverSeesAssessments() {
		assertThat(animalsAs("1.0")).doesNotContain(SUMMARY).doesNotContain("ASSESSED");
		assertThat(animalsAs("2.0")).doesNotContain(SUMMARY);
	}

	@Test
	@WithMockUser(username = "alice")
	void meReportsTheEmployeeRole() {
		webTestClient.get().uri("/me").exchange().expectStatus().isOk()
				.expectBody().jsonPath("$.username").isEqualTo("alice").jsonPath("$.employee").isEqualTo(true);
	}

	@Test
	@WithMockUser(username = "bob")
	void meReportsAPotentialAdopter() {
		webTestClient.get().uri("/me").exchange().expectStatus().isOk()
				.expectBody().jsonPath("$.username").isEqualTo("bob").jsonPath("$.employee").isEqualTo(false);
	}

	@Test
	void meForAnonymousIsEmpty() {
		webTestClient.get().uri("/me").exchange().expectStatus().isOk()
				.expectBody().jsonPath("$.username").isEqualTo("").jsonPath("$.employee").isEqualTo(false);
	}

	private static final String REQUEST = "{\"email\":\"a@email.com\",\"notes\":\"fenced yard\"}";

	@Test
	@WithMockUser(username = "alice")
	void anEmployeeCannotSubmitAnAdoptionRequest() {
		webTestClient.post().uri("/animals/8/adoption-requests").contentType(MediaType.APPLICATION_JSON).bodyValue(REQUEST)
				.exchange().expectStatus().isForbidden();
	}

	@Test
	@WithMockUser(username = "alice")
	void anEmployeeCannotEditAnAdoptionRequest() {
		webTestClient.put().uri("/animals/8/adoption-requests/1").contentType(MediaType.APPLICATION_JSON).bodyValue(REQUEST)
				.exchange().expectStatus().isForbidden();
	}

	@Test
	@WithMockUser(username = "bob")
	void aPotentialAdopterCanSubmitAnAdoptionRequest() {
		webTestClient.post().uri("/animals/8/adoption-requests").contentType(MediaType.APPLICATION_JSON).bodyValue(REQUEST)
				.exchange().expectStatus().isCreated();
	}
}
