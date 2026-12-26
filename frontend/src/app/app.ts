import { Component, effect, inject } from '@angular/core';
import { RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';
import { AuthService } from './core/auth.service';
import { UnreadService } from './core/unread.service';

@Component({
  selector: 'app-root',
  imports: [RouterLink, RouterLinkActive, RouterOutlet],
  template: `
    <header class="topbar">
      <a routerLink="/" class="brand"><img src="favicon.svg" alt="" width="28" height="28"> E-Bank</a>
      @if (auth.authenticated()) {
        <nav aria-label="Navigation principale">
          @if (auth.role() === 'CLIENT') {
            <a routerLink="/espace" routerLinkActive="active" [routerLinkActiveOptions]="{ exact: true }" ariaCurrentWhenActive="page">Mes demandes</a>
            <a routerLink="/espace/nouvelle-demande" routerLinkActive="active" ariaCurrentWhenActive="page">Nouvelle demande</a>
            <a routerLink="/espace/notifications" routerLinkActive="active" ariaCurrentWhenActive="page">
              Notifications @if (unread.count()) { <span class="count" [attr.aria-label]="unread.count() + ' non lues'">{{ unread.count() }}</span> }
            </a>
            <a routerLink="/espace/releves" routerLinkActive="active" ariaCurrentWhenActive="page">Relevés</a>
            <a routerLink="/espace/telegram" routerLinkActive="active" ariaCurrentWhenActive="page">Telegram</a>
          } @else if (auth.role() === 'CONSEILLER') {
            <a routerLink="/conseiller" routerLinkActive="active" ariaCurrentWhenActive="page">Demandes de crédit</a>
          }
        </nav>
        <div class="identity">
          <span>{{ auth.name() }}</span>
          <button type="button" class="secondary" (click)="auth.logout()">Se déconnecter</button>
        </div>
      }
    </header>
    <main><router-outlet /></main>
  `,
})
export class App {
  protected readonly auth = inject(AuthService);
  protected readonly unread = inject(UnreadService);

  constructor() {
    effect((onCleanup) => {
      if (this.auth.role() !== 'CLIENT') return;
      this.unread.refresh();
      const timer = setInterval(() => this.unread.refresh(), 15_000);
      onCleanup(() => clearInterval(timer));
    });
  }
}
