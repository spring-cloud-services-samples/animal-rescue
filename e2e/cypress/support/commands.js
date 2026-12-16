// Signs in through whichever login the stack provides, without driving the UI across origins:
//  - gateway mode: SSO against the Local Authorization Server (follow the redirect chain to the login form, post the
//    credentials, follow back through the gateway; the gateway's session cookie ends up in the browser's cookie jar)
//  - default mode: the backend's form login. Also done with cy.request: the login page is on another origin (the backend,
//    :8080) than the app (:3000) and Cypress 15 does not drive that cross-origin navigation reliably.
Cypress.Commands.add('login', (username = Cypress.env('username'), password = Cypress.env('password')) => {
    cy.clearCookies(); // switching users: an existing gateway session would skip the login form
    if (Cypress.env('gateway')) {
        const html = {Accept: 'text/html,application/xhtml+xml'};
        cy.request({url: '/rescue/login', headers: html}).then(loginPage => {
            const csrf = /name="_csrf" value="([^"]+)"/.exec(loginPage.body)[1];
            cy.request({
                method: 'POST',
                url: `${Cypress.env('authServer')}/login`,
                headers: html,
                form: true,
                body: {_csrf: csrf, username, password},
            });
        });
    } else {
        cy.request({method: 'POST', url: `${Cypress.env('backendUrl')}/login`, form: true, body: {username, password}});
    }
    cy.visit('/');
});

// The animals endpoint is paginated (3 per page): keep pressing "Load More" until every animal is shown
Cypress.Commands.add('loadAllAnimals', () => {
    cy.get('.ui.card').should('have.length.greaterThan', 0);
    cy.get('.ui.card').its('length').then(before => {
        cy.get('body').then($body => {
            if ($body.find('button:contains("Load More")').length) {
                if (Cypress.env('gateway')) {
                    // GET /api/animals is rate limited by the gateway (RateLimit=2,10s): stay under it
                    cy.wait(5500); // eslint-disable-line cypress/no-unnecessary-waiting
                }
                cy.contains('button', 'Load More').click();
                cy.get('.ui.card').should('have.length.greaterThan', before);
                cy.loadAllAnimals();
            }
        });
    });
});

// Adopt/edit/delete each refetch the animal list, and the gateway rate limits GET /api/animals (RateLimit=2,10s):
// let the limit window pass first when running through the gateway
Cypress.Commands.add('pace', () => {
    if (Cypress.env('gateway')) {
        cy.wait(10500); // eslint-disable-line cypress/no-unnecessary-waiting
    }
});
