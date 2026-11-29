import { defineConfig } from 'vitest/config';

// Cada worker mantiene un DOM de Angular. Limitar la concurrencia evita saturar
// la memoria de la laptop y producir timeouts mientras también se prueba la API.
export default defineConfig({
  test: { maxWorkers: 4 },
});
