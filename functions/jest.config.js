module.exports = {
  testEnvironment: "node",
  testTimeout: 30_000, // the emulator's first answers are slow on a busy computer
  silent: true,
  verbose: true,
  roots: ["<rootDir>/test"],
  // Types are checked by `npm run typecheck`, so tests only strip them, which is much faster.
  transform: { "^.+\\.ts$": ["ts-jest", { tsconfig: "tsconfig.test.json", diagnostics: false }] },
  // jose (ID token checks inside firebase-admin) is ESM-only, which Jest can't load. No test verifies tokens.
  moduleNameMapper: { "^jose$": "<rootDir>/test/jose-stub.js" },
};
