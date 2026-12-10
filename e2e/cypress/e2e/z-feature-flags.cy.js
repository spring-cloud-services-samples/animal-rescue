// Runs only when the stack was started with --config-server (Application Configuration + feature flags).
// Named to run after rescue.cy.js: both spec files load the animal list, which the gateway rate limits.
const describeWithConfigServer = Cypress.env('configServer') ? describe : describe.skip;

describeWithConfigServer('feature flags (Application Configuration)', () => {

  const setChatEnabled = variant => cy.task('setFlag', {
    file: 'animal-rescue-backend.flags.yaml',
    flag: 'chat-enabled',
    variant,
  });

  // the backend polls flags every 10s and the page checks the backend every 15s
  const flagChangeTimeout = 60000;

  before(() => {
    cy.pace();
    cy.visit('/');
  });

  after(() => {
    setChatEnabled('on');
  });

  it('shows the chat button while chat-enabled is on', () => {
    cy.get('.chat-fab').should('be.visible');
  });

  it('hides the chat button after chat-enabled is switched off', () => {
    setChatEnabled('off');
    cy.get('.chat-fab', {timeout: flagChangeTimeout}).should('not.exist');
  });

  it('shows the chat button again when chat-enabled is switched back on', () => {
    setChatEnabled('on');
    cy.get('.chat-fab', {timeout: flagChangeTimeout}).should('be.visible');
  });

});
