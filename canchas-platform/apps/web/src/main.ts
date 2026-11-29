import { bootstrapApplication } from '@angular/platform-browser';
import { appConfig } from './app/app.config';
import { App } from './app/app';
import { initializeMonitoring } from './app/core/monitoring/monitoring';

bootstrapApplication(App, appConfig)
  .then(() => {
    const scheduleIdle =
      typeof window !== 'undefined' && 'requestIdleCallback' in window
        ? (cb: () => void) =>
            (
              window as Window & { requestIdleCallback: (fn: () => void) => number }
            ).requestIdleCallback(cb)
        : (cb: () => void) => setTimeout(cb, 1500);
    scheduleIdle(() => {
      void initializeMonitoring();
    });
  })
  .catch((err) => console.error(err));
