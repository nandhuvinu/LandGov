import firebaseRulesPlugin from '@firebase/eslint-plugin-security-rules';

export default [
  {
    ignores: ['dist/**/*', 'node_modules/**/*', 'android-app/**/*', 'django-backend/**/*'],
  },
  firebaseRulesPlugin.configs['flat/recommended'],
];
