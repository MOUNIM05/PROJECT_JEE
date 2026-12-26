import { Component, effect, inject, signal, untracked } from '@angular/core';
import { ApiService, Notice, Page, errorMessage } from '../core/api.service';
import { MadPipe, Pager, StatusBadge, WhenPipe } from '../core/format';
import { UnreadService } from '../core/unread.service';

@Component({
  selector: 'app-notifications',
  imports: [MadPipe, WhenPipe, StatusBadge, Pager],
  template: `
    <div class="heading">
      <h1>Notifications</h1>
      @if (unread.count()) { <button type="button" class="secondary" (click)="readAll()">Tout marquer comme lu</button> }
    </div>
    @if (error()) { <p class="alert" role="alert">{{ error() }}</p> }
    @if (result(); as page) {
      @for (notice of page.content; track notice.id) {
        <article class="card" [class.unread]="!notice.read">
          <div class="row"><app-status [value]="notice.status" /><span class="hint">{{ notice.read ? 'Lue' : 'Non lue' }} · {{ notice.createdAt | when }}</span></div>
          <p>Votre demande de {{ notice.amount | mad }} sur {{ notice.durationMonths }} mois a été {{ notice.status === 'ACCEPTEE' ? 'acceptée' : 'refusée' }}.</p>
          <dl>
            <div><dt>Référence</dt><dd class="reference">{{ notice.reference }}</dd></div>
            @if (notice.reason) { <div class="wide"><dt>{{ notice.status === 'REFUSEE' ? 'Motif du refus' : 'Commentaire' }}</dt><dd>{{ notice.reason }}</dd></div> }
          </dl>
          @if (!notice.read) { <button type="button" class="secondary" (click)="read(notice)">Marquer comme lue</button> }
        </article>
      } @empty {
        <p class="empty">Aucune notification. Vous serez averti ici dès qu'un conseiller aura répondu à une demande.</p>
      }
      <app-pager [page]="page.page.number" [total]="page.page.totalPages" [go]="load" />
    } @else if (!error()) { <p>Chargement…</p> }
  `,
})
export class Notifications {
  private readonly api = inject(ApiService);
  protected readonly unread = inject(UnreadService);
  protected readonly result = signal<Page<Notice> | null>(null);
  protected readonly error = signal('');
  private current = 0;

  constructor() {
    // Premier affichage, puis à chaque variation du compteur de non lues.
    effect(() => { this.unread.count(); untracked(() => this.load(this.current)); });
  }

  protected readonly load = (page: number): void => {
    this.current = page;
    this.api.notifications(page).subscribe({
      next: (result) => { this.result.set(result); this.error.set(''); },
      error: (failure) => this.error.set(errorMessage(failure)),
    });
  };
  protected read(notice: Notice): void { this.update(this.api.markRead(notice.id)); }
  protected readAll(): void { this.update(this.api.markAllRead()); }
  private update(request: ReturnType<ApiService['markAllRead']>): void {
    request.subscribe({ next: () => this.unread.refresh(), error: (failure) => this.error.set(errorMessage(failure)) });
  }
}
