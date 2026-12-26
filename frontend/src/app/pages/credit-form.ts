import { Component, inject, signal } from '@angular/core';
import { NonNullableFormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { ApiService, Credit, errorMessage } from '../core/api.service';
import { MadPipe, StatusBadge } from '../core/format';

@Component({
  selector: 'app-credit-form',
  imports: [ReactiveFormsModule, RouterLink, MadPipe, StatusBadge],
  template: `
    <h1>Nouvelle demande de crédit</h1>
    @switch (step()) {
      @case ('saisie') {
        <form class="card narrow" [formGroup]="form" (ngSubmit)="review()">
          <label for="amount">Montant souhaité (MAD)</label>
          <input id="amount" type="text" inputmode="decimal" autocomplete="off" formControlName="amount" placeholder="25000"
                 [attr.aria-invalid]="invalid('amount')" aria-describedby="amount-help">
          <p id="amount-help" class="hint" [class.error]="invalid('amount')">
            {{ invalid('amount') ? 'Saisissez un montant supérieur à 0, avec deux décimales au maximum.' : 'Deux décimales au maximum.' }}
          </p>
          <label for="months">Durée (mois)</label>
          <input id="months" type="text" inputmode="numeric" autocomplete="off" formControlName="months" placeholder="24"
                 [attr.aria-invalid]="invalid('months')" aria-describedby="months-help">
          <p id="months-help" class="hint" [class.error]="invalid('months')">Nombre entier, de 1 à 360 mois.</p>
          <button type="submit" class="primary">Vérifier ma demande</button>
        </form>
      }
      @case ('recapitulatif') {
        <section class="card narrow" aria-labelledby="summary">
          <h2 id="summary">Vérifiez avant d'envoyer</h2>
          <dl>
            <div><dt>Montant</dt><dd>{{ amount() | mad }}</dd></div>
            <div><dt>Durée</dt><dd>{{ months() }} mois</dd></div>
          </dl>
          @if (error()) { <p class="alert" role="alert">{{ error() }}</p> }
          <div class="actions">
            <button type="button" class="secondary" [disabled]="sending()" (click)="step.set('saisie')">Modifier</button>
            <button type="button" class="primary" [disabled]="sending()" (click)="confirm()">{{ sending() ? 'Envoi…' : 'Confirmer ma demande' }}</button>
          </div>
        </section>
      }
      @case ('confirmee') {
        <section class="card narrow" role="status">
          <h2>Demande enregistrée</h2>
          <p>Conservez votre référence :</p>
          <p class="reference">{{ saved()!.reference }}</p>
          <p><app-status [value]="saved()!.status" /></p>
          <div class="actions">
            <button type="button" class="secondary" (click)="restart()">Déposer une autre demande</button>
            <a routerLink="/espace" class="primary">Suivre mes demandes</a>
          </div>
        </section>
      }
    }
  `,
})
export class CreditForm {
  private readonly api = inject(ApiService);
  protected readonly form = inject(NonNullableFormBuilder).group({
    amount: ['', [Validators.required, Validators.pattern(/^(?=.*[1-9])\s*\d(?:\s?\d){0,12}(?:[.,]\d{1,2})?\s*$/)]],
    months: ['', [Validators.required, Validators.pattern(/^\s*\d{1,3}\s*$/), Validators.min(1), Validators.max(360)]],
  });
  protected readonly step = signal<'saisie' | 'recapitulatif' | 'confirmee'>('saisie');
  protected readonly amount = signal(0);
  protected readonly months = signal(0);
  protected readonly sending = signal(false);
  protected readonly error = signal('');
  protected readonly saved = signal<Credit | null>(null);
  private key = '';

  protected invalid(name: 'amount' | 'months'): boolean {
    const control = this.form.controls[name];
    return control.invalid && control.touched;
  }

  protected review(): void {
    this.form.markAllAsTouched();
    if (this.form.invalid) return;
    this.amount.set(Number(this.form.value.amount!.replace(/\s/g, '').replace(',', '.')));
    this.months.set(Number(this.form.value.months));
    this.error.set('');
    // Une clé par récapitulatif : reconfirmer après une coupure réseau ne crée pas de doublon.
    this.key = crypto.randomUUID();
    this.step.set('recapitulatif');
  }

  protected confirm(): void {
    if (this.sending()) return;
    this.sending.set(true);
    this.error.set('');
    this.api.submitCredit(this.amount(), this.months(), this.key).subscribe({
      next: (credit) => { this.saved.set(credit); this.sending.set(false); this.step.set('confirmee'); },
      error: (failure) => { this.error.set(errorMessage(failure)); this.sending.set(false); },
    });
  }

  protected restart(): void {
    this.form.reset();
    this.step.set('saisie');
  }
}
