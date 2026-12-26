import { Injectable, computed, signal } from '@angular/core';
import Keycloak from 'keycloak-js';

export type Role = 'CLIENT' | 'CONSEILLER';
export const KEYCLOAK = { url: 'http://localhost:8180', realm: 'ebank', clientId: 'ebank-angular' };

/** Session OpenID Connect (code + PKCE). Les jetons restent en mémoire, jamais dans le stockage du navigateur. */
@Injectable({ providedIn: 'root' })
export class AuthService {
  private readonly keycloak = new Keycloak(KEYCLOAK);
  private readonly claims = signal<Record<string, any> | null>(null);

  readonly unavailable = signal(false);
  readonly authenticated = computed(() => this.claims() !== null);
  readonly name = computed(() => this.claims()?.['name'] ?? this.claims()?.['preferred_username'] ?? '');
  readonly role = computed<Role | null>(() => {
    const roles: string[] = this.claims()?.['realm_access']?.roles ?? [];
    return roles.includes('CONSEILLER') ? 'CONSEILLER' : roles.includes('CLIENT') ? 'CLIENT' : null;
  });

  async init(): Promise<void> {
    const update = () => this.claims.set(this.keycloak.tokenParsed ?? null);
    this.keycloak.onAuthSuccess = update;
    this.keycloak.onAuthRefreshSuccess = update;
    this.keycloak.onAuthLogout = () => this.claims.set(null);
    try {
      await this.keycloak.init({
        onLoad: 'check-sso',
        pkceMethod: 'S256',
        checkLoginIframe: false,
        silentCheckSsoRedirectUri: `${location.origin}/silent-check-sso.html`,
      });
    } catch {
      this.unavailable.set(true);
    }
  }

  login(path = '/'): Promise<void> {
    return this.keycloak.login({ redirectUri: location.origin + path });
  }

  logout(): Promise<void> {
    return this.keycloak.logout({ redirectUri: location.origin });
  }

  /** Jeton valide au moins 30 secondes, renouvelé si besoin. Une session terminée renvoie à la connexion. */
  async token(): Promise<string | undefined> {
    if (!this.keycloak.authenticated) return undefined;
    try {
      await this.keycloak.updateToken(30);
      return this.keycloak.token;
    } catch {
      this.claims.set(null);
      await this.login(location.pathname);
      return undefined;
    }
  }
}
