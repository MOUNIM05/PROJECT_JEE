import { Component, Pipe, PipeTransform, computed, input } from '@angular/core';
import { CreditStatus } from './api.service';

/** Durée lisible à partir de secondes : « 45 s », « 12 min », « 3 h 20 min », « 2 j 4 h ». */
export function formatDuration(seconds: number | null): string {
  if (seconds === null) return '—';
  if (seconds < 60) return `${Math.round(seconds)} s`;
  const minutes = Math.round(seconds / 60);
  if (minutes < 60) return `${minutes} min`;
  const pair = (big: number, bigUnit: string, small: number, unit: string) => `${big} ${bigUnit}` + (small ? ` ${small} ${unit}` : '');
  if (minutes < 1440) return pair(Math.floor(minutes / 60), 'h', minutes % 60, 'min');
  const hours = Math.round(minutes / 60);
  return pair(Math.floor(hours / 24), 'j', hours % 24, 'h');
}

@Pipe({ name: 'mad' })
export class MadPipe implements PipeTransform {
  private readonly format = new Intl.NumberFormat('fr-FR', { minimumFractionDigits: 2, maximumFractionDigits: 2 });
  transform(value: number): string {
    return `${this.format.format(value)} MAD`;
  }
}

@Pipe({ name: 'when' })
export class WhenPipe implements PipeTransform {
  private readonly format = new Intl.DateTimeFormat('fr-FR', { dateStyle: 'medium', timeStyle: 'short' });
  transform(value: string | null | undefined): string {
    return value ? this.format.format(new Date(value)) : '—';
  }
}

const STATUS = {
  EN_ATTENTE: { label: 'En attente', icon: '◷', style: 'pending' },
  ACCEPTEE: { label: 'Acceptée', icon: '✓', style: 'accepted' },
  REFUSEE: { label: 'Refusée', icon: '✕', style: 'rejected' },
} as const;

@Component({
  selector: 'app-status',
  template: `<span class="status" [class]="view().style"><span aria-hidden="true">{{ view().icon }}</span> {{ view().label }}</span>`,
})
export class StatusBadge {
  readonly value = input.required<CreditStatus>();
  protected readonly view = computed(() => STATUS[this.value()]);
}

@Component({
  selector: 'app-pager',
  template: `
    @if (total() > 1) {
      <nav class="pager" aria-label="Pagination">
        <button type="button" class="secondary" [disabled]="page() === 0" (click)="go()(page() - 1)">Précédent</button>
        <span>Page {{ page() + 1 }} sur {{ total() }}</span>
        <button type="button" class="secondary" [disabled]="page() + 1 >= total()" (click)="go()(page() + 1)">Suivant</button>
      </nav>
    }
  `,
})
export class Pager {
  readonly page = input.required<number>();
  readonly total = input.required<number>();
  readonly go = input.required<(page: number) => void>();
}
