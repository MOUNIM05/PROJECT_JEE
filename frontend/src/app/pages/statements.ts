import { Component, inject, signal } from '@angular/core';
import { ApiService, Statement, errorMessage } from '../core/api.service';
import { MadPipe, WhenPipe } from '../core/format';

@Component({
  selector: 'app-statements',
  imports: [MadPipe, WhenPipe],
  template: `
    <div class="heading">
      <h1>Mes relevés</h1>
      <label class="inline">Mois <input type="month" [value]="month()" [max]="latest" (change)="select($any($event.target).value)"></label>
    </div>
    @if (error()) { <p class="alert" role="alert">{{ error() }}</p> }
    @for (statement of statements(); track statement.accountId) {
      <section class="card">
        <h2>Compte {{ statement.accountType === 'SAVING' ? 'épargne' : 'courant' }}</h2>
        <p class="reference">{{ statement.accountId }}</p>
        <dl>
          <div><dt>Solde initial</dt><dd>{{ statement.openingBalance | mad }}</dd></div>
          <div><dt>Crédits</dt><dd>{{ statement.totalCredits | mad }}</dd></div>
          <div><dt>Débits</dt><dd>{{ statement.totalDebits | mad }}</dd></div>
          <div><dt>Solde final</dt><dd>{{ statement.closingBalance | mad }}</dd></div>
        </dl>
        @if (statement.operations.length) {
          <div class="table"><table>
            <thead><tr><th scope="col">Date</th><th scope="col">Libellé</th><th scope="col" class="number">Montant</th></tr></thead>
            <tbody>
              @for (line of statement.operations; track $index) {
                <tr><td>{{ line.date | when }}</td><td>{{ line.description || (line.type === 'CREDIT' ? 'Crédit' : 'Débit') }}</td>
                  <td class="number">{{ line.type === 'CREDIT' ? '+' : '−' }}{{ line.amount | mad }}</td></tr>
              }
            </tbody>
          </table></div>
        } @else { <p class="hint">Aucune opération ce mois-ci.</p> }
      </section>
    } @empty {
      @if (loaded() && !error()) { <p class="empty">Aucun compte sur cette période.</p> }
    }
  `,
})
export class Statements {
  private readonly api = inject(ApiService);
  protected readonly latest = new Date().toISOString().slice(0, 7);
  protected readonly month = signal(this.latest);
  protected readonly statements = signal<Statement[]>([]);
  protected readonly loaded = signal(false);
  protected readonly error = signal('');

  constructor() { this.select(this.latest); }

  protected select(month: string): void {
    if (!/^\d{4}-\d{2}$/.test(month)) return;
    this.month.set(month);
    this.api.statements(month).subscribe({
      next: (statements) => { this.statements.set(statements); this.error.set(''); this.loaded.set(true); },
      error: (failure) => { this.statements.set([]); this.error.set(errorMessage(failure)); },
    });
  }
}
