import { Component, DestroyRef, computed, inject, signal } from '@angular/core';
import { ApiService, Credit, Dashboard, Page, errorMessage } from '../core/api.service';
import { MadPipe, Pager, StatusBadge, WhenPipe, formatDuration } from '../core/format';

@Component({
  selector: 'app-advisor',
  imports: [MadPipe, WhenPipe, StatusBadge, Pager],
  template: `
    <h1>Demandes de crédit</h1>
    <form class="filters" (submit)="$event.preventDefault()">
      <label>Déposées du <input type="date" [value]="from()" [max]="to()" (change)="from.set($any($event.target).value); reload()"></label>
      <label>au <input type="date" [value]="to()" [min]="from()" (change)="to.set($any($event.target).value); reload()"></label>
      @if (from() || to()) { <button type="button" class="secondary" (click)="from.set(''); to.set(''); reload()">Toutes les dates</button> }
    </form>
    @if (error()) { <p class="alert" role="alert">{{ error() }}</p> }
    @if (metrics(); as values) {
      <dl class="tiles">
        <div class="tile"><dt><span class="mark pending" aria-hidden="true">◷</span> En attente</dt><dd data-metric="pending">{{ values.pending }}</dd></div>
        <div class="tile"><dt><span class="mark accepted" aria-hidden="true">✓</span> Acceptées</dt><dd data-metric="accepted">{{ values.accepted }}</dd></div>
        <div class="tile"><dt><span class="mark rejected" aria-hidden="true">✕</span> Refusées</dt><dd data-metric="rejected">{{ values.rejected }}</dd></div>
        <div class="tile"><dt>Délai moyen de décision</dt><dd data-metric="delay">{{ delay() }}</dd></div>
      </dl>
    }
    <label class="inline">Statut
      <select (change)="status.set($any($event.target).value); load(0)">
        <option value="">Tous</option><option value="EN_ATTENTE">En attente</option><option value="ACCEPTEE">Acceptées</option><option value="REFUSEE">Refusées</option>
      </select>
    </label>
    @if (result(); as page) {
      @for (credit of page.content; track credit.reference) {
        <article class="card" [attr.data-reference]="credit.reference">
          <div class="row"><strong class="amount">{{ credit.amount | mad }}</strong><app-status [value]="credit.status" /></div>
          <dl>
            <div><dt>Client</dt><dd>n° {{ credit.customerId }}</dd></div>
            <div><dt>Durée</dt><dd>{{ credit.durationMonths }} mois</dd></div>
            <div><dt>Canal</dt><dd>{{ credit.channel === 'TELEGRAM' ? 'Telegram' : 'Angular' }}</dd></div>
            <div><dt>Déposée le</dt><dd>{{ credit.submittedAt | when }}</dd></div>
            @if (credit.decidedAt) { <div><dt>Décision le</dt><dd>{{ credit.decidedAt | when }}</dd></div> }
            <div><dt>Référence</dt><dd class="reference">{{ credit.reference }}</dd></div>
            @if (credit.decisionReason) { <div class="wide"><dt>Motif</dt><dd>{{ credit.decisionReason }}</dd></div> }
          </dl>
          @if (credit.status === 'EN_ATTENTE') {
            @if (selected() === credit.reference) {
              <div class="decision">
                <label for="reason">Motif de la décision, visible par le client</label>
                <textarea id="reason" rows="3" maxlength="1000" [value]="reason()" (input)="reason.set($any($event.target).value)"></textarea>
                <div class="actions">
                  <button type="button" class="secondary" [disabled]="sending()" (click)="selected.set('')">Annuler</button>
                  <button type="button" class="danger" [disabled]="sending() || !reason().trim()" (click)="decide('reject')">Refuser la demande</button>
                  <button type="button" class="primary" [disabled]="sending() || !reason().trim()" (click)="decide('accept')">Accepter la demande</button>
                </div>
              </div>
            } @else {
              <button type="button" class="secondary" (click)="open(credit)">Traiter la demande</button>
            }
          }
        </article>
      } @empty { <p class="empty">Aucune demande ne correspond à ces filtres.</p> }
      <app-pager [page]="page.page.number" [total]="page.page.totalPages" [go]="load" />
    }
  `,
})
export class Advisor {
  private readonly api = inject(ApiService);
  protected readonly from = signal('');
  protected readonly to = signal('');
  protected readonly status = signal('');
  protected readonly metrics = signal<Dashboard | null>(null);
  protected readonly result = signal<Page<Credit> | null>(null);
  protected readonly selected = signal('');
  protected readonly reason = signal('');
  protected readonly sending = signal(false);
  protected readonly error = signal('');
  protected readonly delay = computed(() => formatDuration(this.metrics()?.averageProcessingSeconds ?? null));
  private current = 0;

  constructor() {
    this.reload();
    const timer = setInterval(() => { if (!this.sending()) this.refresh(); }, 15_000);
    inject(DestroyRef).onDestroy(() => clearInterval(timer));
  }

  protected reload(): void {
    this.current = 0;
    this.refresh();
  }

  protected readonly load = (page: number): void => {
    this.current = page;
    this.api.credits({ ...this.period(), status: this.status() }, page).subscribe({ next: (result) => this.result.set(result), error: this.fail });
  };

  protected open(credit: Credit): void {
    this.reason.set('');
    this.selected.set(credit.reference);
  }

  protected decide(decision: 'accept' | 'reject'): void {
    this.sending.set(true);
    this.api.decide(this.selected(), decision, this.reason().trim()).subscribe({
      next: () => { this.sending.set(false); this.selected.set(''); this.refresh(); },
      // Un conflit signifie qu'un autre conseiller a déjà répondu : la liste est actualisée avec le message.
      error: (failure) => { this.sending.set(false); this.refresh(); this.fail(failure); },
    });
  }

  private refresh(): void {
    this.error.set('');
    this.api.dashboard(this.period()).subscribe({ next: (metrics) => this.metrics.set(metrics), error: this.fail });
    this.load(this.current);
  }
  private readonly fail = (failure: unknown) => this.error.set(errorMessage(failure));
  private period() { return { from: this.from(), to: this.to() }; }
}
