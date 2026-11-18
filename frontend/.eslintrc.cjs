module.exports = {
  root: true,
  env: {browser: true, es2022: true},
  parserOptions: {ecmaVersion: 'latest', sourceType: 'module', ecmaFeatures: {jsx: true}},
  extends: [
    'eslint:recommended',
    'plugin:react/recommended',
    'plugin:react/jsx-runtime',
    'plugin:react-hooks/recommended',
  ],
  settings: {react: {version: 'detect'}},
  ignorePatterns: ['build', 'node_modules', 'node'],
  rules: {
    'react/prop-types': 'off',
    'semi': ['error', 'always'],
    'comma-dangle': ['error', 'always-multiline'],
    'no-unused-vars': ['error'],
    'no-useless-constructor': ['error'],
  },
};
