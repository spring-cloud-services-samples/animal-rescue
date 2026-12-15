import cypress from 'eslint-plugin-cypress';

export default [
  cypress.configs.recommended,
  {
    files: ['cypress/**/*.js', 'cypress.config.js'],
    languageOptions: {ecmaVersion: 2022, sourceType: 'commonjs'},
    rules: {
      semi: ['error', 'always'],
      'comma-dangle': ['error', 'always-multiline'],
    },
  },
  {
    files: ['cypress/**/*.js'],
    languageOptions: {sourceType: 'module'},
  },
];
