package io.spring.cloud.samples.animalrescue.backend.domain;

import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import dev.openfeature.sdk.Client;
import reactor.core.publisher.Flux;

import io.spring.cloud.samples.animalrescue.backend.messaging.AssessmentPublisher;

import org.springframework.stereotype.Service;

/** Reads adoption requests and, for employees when the adoption-assessment flag is on, attaches the AI assessment (or PENDING). */
@Service
public class AdoptionRequestService {

	private final AdoptionRequestRepository repository;
	private final AssessmentStore assessments;
	private final Client flags;

	public AdoptionRequestService(AdoptionRequestRepository repository, AssessmentStore assessments, Client flags) {
		this.repository = repository;
		this.assessments = assessments;
		this.flags = flags;
	}

	/**
	 * @param withAssessments true only for animal rescue employees: assessments are internal notes about people, so
	 *                        potential adopters (and anonymous visitors) never see them
	 */
	public Flux<AdoptionRequest> findByAnimal(Long animal, boolean withAssessments) {
		Flux<AdoptionRequest> found = repository.findByAnimal(animal);
		if (!withAssessments || !flags.getBooleanValue(AssessmentPublisher.FLAG, false)) {
			return found;
		}
		return found.collectList().flatMapMany(list -> assessments
				.findAll(list.stream().map(AdoptionRequest::getId).toList())
				.collectMap(s -> s.requestId, Function.identity())
				.map(byRequest -> attach(list, byRequest))
				.flatMapMany(Flux::fromIterable));
	}

	private static java.util.List<AdoptionRequest> attach(java.util.List<AdoptionRequest> list, Map<Long, StoredAssessment> byRequest) {
		list.forEach(request -> {
			StoredAssessment stored = byRequest.get(request.getId());
			boolean current = stored != null && stored.revision >= request.getRevision();
			request.setAssessment(current ? AssessmentStore.toView(stored) : AssessmentView.pending());
		});
		return list;
	}
}
