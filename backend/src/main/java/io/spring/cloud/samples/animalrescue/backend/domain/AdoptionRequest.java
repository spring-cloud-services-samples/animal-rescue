package io.spring.cloud.samples.animalrescue.backend.domain;

import jakarta.validation.constraints.NotNull;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.Transient;


public class AdoptionRequest {
	@Id
	private Long id;

	@NotNull
	private String adopterName;

	@NotNull
	private String email;

	private String notes;

	private Long animal;

	/** Incremented when the notes change, so a late assessment of old notes is not shown as current. */
	private int revision = 1;

	/** Set only when the adoption-assessment flag is on. */
	@Transient
	private AssessmentView assessment;

	@Override
	public String toString() {
		return "AdoptionRequest{" +
			", id='" + id + '\'' +
			", adopterName='" + adopterName + '\'' +
			", email='" + email + '\'' +
			", notes='" + notes + '\'' +
			", animal='" + animal + '\'' +
			'}';
	}

	public Long getId() {
		return id;
	}

	public void setId(Long id) {
		this.id = id;
	}

	public String getAdopterName() {
		return adopterName;
	}

	public void setAdopterName(String adopterName) {
		this.adopterName = adopterName;
	}

	public String getEmail() {
		return email;
	}

	public void setEmail(String email) {
		this.email = email;
	}

	public String getNotes() {
		return notes;
	}

	public void setNotes(String notes) {
		this.notes = notes;
	}

	public Long getAnimal() {
		return animal;
	}

	public void setAnimal(Long animal) {
		this.animal = animal;
	}

	public int getRevision() {
		return revision;
	}

	public void setRevision(int revision) {
		this.revision = revision;
	}

	public AssessmentView getAssessment() {
		return assessment;
	}

	public void setAssessment(AssessmentView assessment) {
		this.assessment = assessment;
	}
}
