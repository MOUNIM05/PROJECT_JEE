import { Component, inject, signal } from '@angular/core';
import { ApiService, TelegramLink, errorMessage } from '../core/api.service';
import { WhenPipe } from '../core/format';

@Component({
  selector: 'app-telegram',
  imports: [WhenPipe],
  template: `
    <h1>Demande de crédit par Telegram</h1>
    @if (error()) { <p class="alert" role="alert">{{ error() }}</p> }
    @if (link(); as current) {
      <section class="card narrow">
        @if (current.linked) {
          <h2>Compte Telegram associé</h2>
          <p>Depuis le {{ current.linkedAt | when }}. Envoyez <code>/credit</code> au bot E-Bank pour déposer une demande.</p>
          <button type="button" class="secondary" (click)="unlink()">Dissocier ce compte</button>
        } @else {
          <h2>Associer votre compte</h2>
          @if (code()) {
            <p>Envoyez ce message au bot E-Bank dans les 10 minutes :</p>
            <p class="code">/lier {{ code() }}</p>
            <p class="hint">Ce code ne sert qu'une fois. Ne le communiquez à personne.</p>
            <button type="button" class="secondary" (click)="refresh()">J'ai envoyé le message</button>
          } @else {
            <p>Un code temporaire relie votre compte Telegram à votre espace client.</p>
            <button type="button" class="primary" (click)="generate()">Générer un code</button>
          }
        }
      </section>
    }
  `,
})
export class Telegram {
  private readonly api = inject(ApiService);
  protected readonly link = signal<TelegramLink | null>(null);
  protected readonly code = signal('');
  protected readonly error = signal('');
  private readonly fail = (failure: unknown) => this.error.set(errorMessage(failure));

  constructor() { this.refresh(); }

  protected refresh(): void {
    this.api.telegramLink().subscribe({
      next: (link) => {
        this.link.set(link);
        this.error.set(!link.linked && this.code() ? "Le compte n'est pas encore associé. Envoyez le message au bot, puis réessayez." : '');
      },
      error: this.fail,
    });
  }
  protected generate(): void {
    this.api.telegramCode().subscribe({ next: ({ code }) => { this.code.set(code); this.error.set(''); }, error: this.fail });
  }
  protected unlink(): void {
    this.api.telegramUnlink().subscribe({ next: () => { this.code.set(''); this.refresh(); }, error: this.fail });
  }
}
