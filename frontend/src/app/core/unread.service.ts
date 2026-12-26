import { Injectable, inject, signal } from '@angular/core';
import { ApiService } from './api.service';

/** Nombre de notifications non lues, partagé entre le menu et la page des notifications. */
@Injectable({ providedIn: 'root' })
export class UnreadService {
  private readonly api = inject(ApiService);
  readonly count = signal(0);
  refresh(): void {
    this.api.unreadCount().subscribe({ next: ({ unread }) => this.count.set(unread), error: () => {} });
  }
}
