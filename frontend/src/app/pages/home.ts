import { Component, inject } from '@angular/core';
import { AuthService } from '../core/auth.service';

@Component({
  selector: 'app-home',
  template: `
    <section class="welcome">
      <h1>Votre crédit, de la demande à la décision</h1>
      <p>Déposez une demande, suivez son traitement et recevez la réponse de votre conseiller dans votre espace.</p>
      @if (auth.unavailable()) {
        <p class="alert" role="alert">Le service de connexion ne répond pas. Vérifiez que Keycloak est démarré, puis actualisez la page.</p>
      } @else if (auth.authenticated()) {
        <p class="alert" role="alert">Votre compte n'a aucun rôle E-Bank. Contactez votre agence.</p>
      } @else {
        <button type="button" class="primary" (click)="auth.login()">Se connecter</button>
      }
    </section>
  `,
})
export class Home {
  protected readonly auth = inject(AuthService);
}
