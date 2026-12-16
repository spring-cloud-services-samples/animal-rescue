// Runs only when the stack was started with --tdf: an adoption request goes through the Tanzu Data Flow pipeline
// (backend -> RabbitMQ -> adoption-assessor -> RabbitMQ -> backend) and the AI assessment shows up in the API
// and as a badge in the UI, for animal rescue employees only (alice). Potential adopters (bob, who submits the
// request) and anonymous visitors never get it, and employees cannot adopt animals.
// With --mock-llm the assessment is decided by e2e/mock-llm; with the real model only the shape is checked.
// Named to run last: it waits for the pipeline and shares the gateway's rate limit on the animal list.
const describeWithTdf = Cypress.env('tdf') ? describe : describe.skip;

describeWithTdf('adoption assessment (Tanzu Data Flow)', () => {

  const api = path => `${Cypress.env('gateway') ? '/api' : ''}${path}`;
  const animalId = 10;
  const employee = Cypress.env('employee');
  const adopter = Cypress.env('username');
  const notes = `We have a fenced yard and plenty of time ${Date.now()}`;
  // the backend polls flags every 10s; the pipeline (and a real model) can take a minute or more
  const pipelineTimeout = 240000;

  const setAssessmentFlag = variant => cy.task('setFlag', {
    file: 'animal-rescue-backend.flags.yaml',
    flag: 'adoption-assessment',
    variant,
  });

  // GET /api/animals is rate limited by the gateway (RateLimit=2,10s) and the open page refreshes it too: space the reads out
  const paced = () => {
    if (Cypress.env('gateway')) {
      cy.wait(5500); // eslint-disable-line cypress/no-unnecessary-waiting
    }
  };

  // Finds this test's adoption request in the animal list (the list is paged: ask for everything)
  const myRequest = () => {
    paced();
    return cy.request({url: api('/animals?size=20'), headers: {'API-Version': '2.0'}}).then(res => {
      const animal = res.body.animals.find(a => a.id === animalId);
      return animal.adoptionRequests.find(r => r.notes === notes);
    });
  };

  // polls until the assessment is no longer PENDING (every 6s: stays under the gateway's rate limit)
  const waitForAssessment = (deadline = Date.now() + pipelineTimeout) => myRequest().then(request => {
    if (request && request.assessment && request.assessment.status === 'ASSESSED') return request;
    expect(Date.now(), 'assessment arrived before the deadline').to.be.lessThan(deadline);
    cy.wait(6000); // eslint-disable-line cypress/no-unnecessary-waiting
    return waitForAssessment(deadline);
  });

  before(() => {
    setAssessmentFlag('on');
    cy.pace(); // the previous spec used up the gateway's rate limit on the animal list
    cy.login(adopter, Cypress.env('password'));
    cy.wait(15000); // eslint-disable-line cypress/no-unnecessary-waiting
  });

  // No flag reset afterwards: the config repo is a throwaway copy, re-synced on every start. (Two flag commits within a
  // second or so of each other were not both picked up by the Config Server, which broke the next spec.)

  describe('a potential adopter', () => {
    it('submits an adoption request', () => {
      cy.request('POST', api(`/animals/${animalId}/adoption-requests`), {email: 'bob@email.com', notes})
        .its('status').should('eq', 201);
    });

    it('is not an employee', () => {
      cy.request(api('/me')).its('body').should('deep.include', {username: adopter, employee: false});
    });

    it('gets no assessments from the API, not even for their own request', () => {
      paced();
      cy.request({url: api('/animals?size=20'), headers: {'API-Version': '2.0'}}).then(res => {
        const requests = res.body.animals.flatMap(a => a.adoptionRequests);
        expect(requests.length).to.be.greaterThan(0);
        expect(JSON.stringify(res.body)).not.to.match(/ASSESSED|PENDING|followUps/);
      });
    });

    it('sees no badges in the UI', () => {
      cy.pace();
      cy.visit('/');
      cy.loadAllAnimals();
      cy.get('.assessment-badge').should('not.exist');
      cy.get('.applicants').should('not.exist');
      cy.get('.ui.card button').should('contain', 'Adopt');
    });
  });

  describe('an animal rescue employee', () => {
    before(() => {
      cy.pace();
      cy.login(employee, Cypress.env('password'));
    });

    it('is an employee', () => {
      cy.request(api('/me')).its('body').should('deep.include', {username: employee, employee: true});
    });

    it('sees PENDING or ASSESSED right after the request, never nothing', () => {
      myRequest().its('assessment.status').should('be.oneOf', ['PENDING', 'ASSESSED']);
    });

    it('gets the assessment produced by the pipeline', () => {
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

    it('does not get the email address through the pipeline', () => {
      myRequest().then(request => {
        expect(JSON.stringify(request.assessment)).not.to.contain('bob@email.com');
      });
    });

    it('sees a badge with the assessment on the animal card', () => {
      cy.pace();
      cy.visit('/');
      cy.loadAllAnimals();
      cy.contains('.ui.card', 'Georgie').within(() => {
        cy.contains('.applicant', adopter).find('.assessment-badge').should('be.visible').then($badge => {
          if (Cypress.env('mockLlm')) {
            expect($badge.text()).to.contain('STRONG fit').and.to.contain('NONE concern');
          }
        });
      });
    });

    it('sees the summary when the badge is hovered', () => {
      cy.contains('.ui.card', 'Georgie').find('.assessment-done').trigger('mouseover');
      cy.contains('.ui.popup', 'AI assessment').should('be.visible').and('contain', 'Questions to ask');
    });

    it('has no way to adopt in the UI', () => {
      cy.get('.ui.card').should('have.length.greaterThan', 0);
      cy.get('.ui.card button').should('not.exist');
    });

    it('cannot adopt through the API', () => {
      cy.request({method: 'POST', url: api(`/animals/${animalId}/adoption-requests`), body: {email: 'alice@email.com', notes: 'x'}, failOnStatusCode: false})
        .its('status').should('eq', 403);
    });
  });

  describe('an anonymous visitor', () => {
    before(() => {
      cy.clearCookies();
    });

    it('gets no assessments from the API', () => {
      paced();
      cy.request({url: api('/animals?size=20'), headers: {'API-Version': '2.0'}}).then(res => {
        expect(JSON.stringify(res.body)).not.to.match(/ASSESSED|PENDING|followUps/);
      });
    });
  });

});
