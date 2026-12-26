import { Component, DestroyRef, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { ApiService, Credit, Page, errorMessage } from '../core/api.service';
import { MadPipe, Pager, StatusBadge, WhenPipe } from '../core/format';

@Component({
  selector: 'app-my-credits',
  imports: [RouterLink, MadPipe, WhenPipe, StatusBadge, Pager],
  template: `
    <div class="heading"><h1>Mes demandes de crédit</h1><a routerLink="/espace/nouvelle-demande" class="primary">Nouvelle demande</a></div>
    @if (error()) { <p class="alert" role="alert">{{ error() }}</p> }
    @if (result(); as page) {
      @for (credit of page.content; track credit.reference) {
        <article class="card">
          <div class="row"><strong class="amount">{{ credit.amount | mad }}</strong><app-status [value]="credit.status" /></div>
          <dl>
            <div><dt>Durée</dt><dd>{{ credit.durationMonths }} mois</dd></div>
            <div><dt>Déposée le</dt><dd>{{ credit.submittedAt | when }}</dd></div>
            <div><dt>Canal</dt><dd>{{ credit.channel === 'TELEGRAM' ? 'Telegram' : 'Espace client' }}</dd></div>
            @if (credit.decidedAt) { <div><dt>Décision le</dt><dd>{{ credit.decidedAt | when }}</dd></div> }
            <div><dt>Référence</dt><dd class="reference">{{ credit.reference }}</dd></div>
            @if (credit.decisionReason) { <div class="wide"><dt>Motif</dt><dd>{{ credit.decisionReason }}</dd></div> }
          </dl>
        </article>
      } @empty {
        <p class="empty">Vous n'avez pas encore déposé de demande.</p>
      }
      <app-pager [page]="page.page.number" [total]="page.page.totalPages" [go]="load" />
    } @else if (!error()) { <p>Chargement…</p> }
  `,
})
export class MyCredits {
  private readonly api = inject(ApiService);
  protected readonly result = signal<Page<Credit> | null>(null);
  protected readonly error = signal('');
  private current = 0;

  constructor() {
    this.load(0);
    // La décision du conseiller apparaît sans recharger la page.
    const timer = setInterval(() => this.load(this.current), 15_000);
    inject(DestroyRef).onDestroy(() => clearInterval(timer));
  }

  protected readonly load = (page: number): void => {
    this.current = page;
    this.api.myCredits(page).subscribe({
      next: (result) => { this.result.set(result); this.error.set(''); },
      error: (failure) => this.error.set(errorMessage(failure)),
    });
  };
}
