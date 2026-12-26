import { HttpClient, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { UrlTree, provideRouter } from '@angular/router';
import { requireRole } from './auth.guard';
import { authInterceptor } from './auth.interceptor';
import { AuthService } from './auth.service';
import { formatDuration } from './format';

describe('accès et présentation', () => {
  const auth = { role: () => 'CLIENT', authenticated: () => true, unavailable: () => false, token: async () => 'jeton', login: vi.fn(async () => {}) };

  beforeEach(() => {
    auth.authenticated = () => true;
    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideHttpClient(withInterceptors([authInterceptor])), provideHttpClientTesting(), { provide: AuthService, useValue: auth }],
    });
  });
  const guard = (role: 'CLIENT' | 'CONSEILLER') =>
    TestBed.runInInjectionContext(() => requireRole(role)({} as never, { url: '/conseiller' } as never)) as Promise<boolean | UrlTree>;

  it('redirige un client hors de l’espace conseiller', async () => {
    expect(await guard('CLIENT')).toBe(true);
    expect(String(await guard('CONSEILLER'))).toBe('/espace');
  });

  it('envoie un visiteur vers Keycloak', async () => {
    auth.authenticated = () => false;
    expect(await guard('CONSEILLER')).toBe(false);
    expect(auth.login).toHaveBeenCalledWith('/conseiller');
  });

  it('ne joint le jeton qu’aux appels de la Gateway', async () => {
    const http = TestBed.inject(HttpClient);
    const server = TestBed.inject(HttpTestingController);
    http.get('/api/credits').subscribe();
    http.get('https://ailleurs.example/x').subscribe();
    await Promise.resolve();
    await Promise.resolve();
    expect(server.expectOne('/api/credits').request.headers.get('Authorization')).toBe('Bearer jeton');
    expect(server.expectOne('https://ailleurs.example/x').request.headers.has('Authorization')).toBe(false);
  });

  it('affiche les délais lisiblement', () => {
    expect([null, 45, 720, 12000, 187200].map(formatDuration)).toEqual(['—', '45 s', '12 min', '3 h 20 min', '2 j 4 h']);
  });
});
