import { inject } from '@angular/core';
import { CanActivateFn, Router } from '@angular/router';
import { AuthService, Role } from './auth.service';

export const homeOf = (role: Role | null): string =>
  role === 'CLIENT' ? '/espace' : role === 'CONSEILLER' ? '/conseiller' : '/';

/** Confort de navigation : l'autorisation réelle est contrôlée par la Gateway et les microservices. */
export const requireRole = (role: Role): CanActivateFn => async (_route, state) => {
  const auth = inject(AuthService);
  const router = inject(Router);
  if (!auth.authenticated()) {
    if (auth.unavailable()) return router.parseUrl('/');
    await auth.login(state.url);
    return false;
  }
  return auth.role() === role || router.parseUrl(homeOf(auth.role()));
};

export const redirectSignedIn: CanActivateFn = () => {
  const role = inject(AuthService).role();
  return role === null || inject(Router).parseUrl(homeOf(role));
};
