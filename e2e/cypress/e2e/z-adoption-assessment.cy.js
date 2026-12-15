// Runs only when the stack was started with --tdf: an adoption request goes through the Tanzu Data Flow pipeline
// (backend -> RabbitMQ -> adoption-assessor -> RabbitMQ -> backend) and the AI assessment shows up in the API.
// With --mock-llm the assessment is decided by e2e/mock-llm; with the real model only the shape is checked.
// Named to run last: it waits for the pipeline and shares the gateway's rate limit on the animal list.
const describeWithTdf = Cypress.env('tdf') ? describe : describe.skip;

describeWithTdf('adoption assessment (Tanzu Data Flow)', () => {

  const api = path => `${Cypress.env('gateway') ? '/api' : ''}${path}`;
  const animalId = 10;
  const notes = `We have a fenced yard and plenty of time ${Date.now()}`;
  // the backend polls flags every 10s; the pipeline (and a real model) can take a minute or more
  const pipelineTimeout = 240000;

  const setAssessmentFlag = variant => cy.task('setFlag', {
    file: 'animal-rescue-backend.flags.yaml',
    flag: 'adoption-assessment',
    variant,
  });

  // Finds this test's adoption request in the animal list (the list is paged: ask for everything)
  const myRequest = () => cy.request({url: api('/animals?size=20'), headers: {'API-Version': '2.0'}}).then(res => {
    const animal = res.body.animals.find(a => a.id === animalId);
    return animal.adoptionRequests.find(r => r.notes === notes);
  });

  // polls until the assessment is no longer PENDING (every 6s: stays under the gateway's rate limit)
  const waitForAssessment = (deadline = Date.now() + pipelineTimeout) => myRequest().then(request => {
    if (request && request.assessment && request.assessment.status === 'ASSESSED') return request;
    expect(Date.now(), 'assessment arrived before the deadline').to.be.lessThan(deadline);
    cy.wait(6000); // eslint-disable-line cypress/no-unnecessary-waiting
    return waitForAssessment(deadline);
  });

  before(() => {
    setAssessmentFlag('on');
    cy.login();
    cy.wait(15000); // eslint-disable-line cypress/no-unnecessary-waiting
  });

  // No flag reset afterwards: the config repo is a throwaway copy, re-synced on every start. (Two flag commits within a
  // second or so of each other were not both picked up by the Config Server, which broke the next spec.)

  it('shows PENDING or ASSESSED right after submitting, never nothing', () => {
    cy.request('POST', api(`/animals/${animalId}/adoption-requests`), {email: 'alice@email.com', notes});
    myRequest().its('assessment.status').should('be.oneOf', ['PENDING', 'ASSESSED']);
  });

  it('adds the assessment produced by the pipeline', () => {
    waitForAssessment().then(request => {
      expect(request.assessment.fit).to.be.oneOf(['STRONG', 'OK', 'WEAK']);
      expect(request.assessment.concern).to.be.oneOf(['NONE', 'LOW', 'HIGH']);
      expect(request.assessment.summary).to.be.a('string').and.not.be.empty;
      if (Cypress.env('mockLlm')) {
        expect(request.assessment.fit).to.equal('STRONG');
        expect(request.assessment.concern).to.equal('NONE');
      }
    });
  });

  it('does not send the email address through the pipeline', () => {
    myRequest().then(request => {
      expect(JSON.stringify(request.assessment)).not.to.contain('alice@email.com');
    });
  });

});
