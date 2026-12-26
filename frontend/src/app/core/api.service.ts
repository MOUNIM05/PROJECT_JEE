import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';

export type CreditStatus = 'EN_ATTENTE' | 'ACCEPTEE' | 'REFUSEE';

export interface Credit {
  reference: string;
  customerId: number;
  amount: number;
  durationMonths: number;
  status: CreditStatus;
  channel: 'ANGULAR' | 'TELEGRAM';
  submittedAt: string;
  decidedAt: string | null;
  decisionReason: string | null;
}
export interface Page<T> {
  content: T[];
  page: { size: number; number: number; totalElements: number; totalPages: number };
}
export interface Dashboard {
  pending: number;
  accepted: number;
  rejected: number;
  averageProcessingSeconds: number | null;
}
export interface Notice {
  id: number;
  reference: string;
  status: 'ACCEPTEE' | 'REFUSEE';
  amount: number;
  durationMonths: number;
  reason: string | null;
  createdAt: string;
  read: boolean;
}
export interface Statement {
  accountId: string;
  accountType: 'CURRENT' | 'SAVING';
  month: string;
  currency: string;
  openingBalance: number;
  totalCredits: number;
  totalDebits: number;
  closingBalance: number;
  operations: { date: string; type: 'CREDIT' | 'DEBIT'; amount: number; reference: string; description: string | null }[];
}
export interface TelegramLink {
  linked: boolean;
  linkedAt?: string;
}
export interface Period {
  from?: string;
  to?: string;
}

const clean = (values: object): Record<string, string | number> =>
  Object.fromEntries(Object.entries(values).filter(([, value]) => value !== undefined && value !== null && value !== ''));

@Injectable({ providedIn: 'root' })
export class ApiService {
  private readonly http = inject(HttpClient);

  /** La clé d'idempotence évite un second dépôt si la même confirmation est renvoyée. */
  submitCredit(amount: number, durationMonths: number, key: string): Observable<Credit> {
    return this.http.post<Credit>('/api/credits', { amount, durationMonths, channel: 'ANGULAR' }, { headers: { 'Idempotency-Key': key } });
  }
  myCredits(page: number, size = 10): Observable<Page<Credit>> {
    return this.http.get<Page<Credit>>('/api/credits/my-requests', { params: { page, size } });
  }
  credits(filter: Period & { status?: string }, page: number, size = 10): Observable<Page<Credit>> {
    return this.http.get<Page<Credit>>('/api/credits', { params: clean({ ...filter, page, size }) });
  }
  dashboard(period: Period): Observable<Dashboard> {
    return this.http.get<Dashboard>('/api/credits/dashboard', { params: clean(period) });
  }
  decide(reference: string, decision: 'accept' | 'reject', reason: string): Observable<Credit> {
    return this.http.patch<Credit>(`/api/credits/${encodeURIComponent(reference)}/${decision}`, { reason });
  }
  notifications(page: number, size = 10): Observable<Page<Notice>> {
    return this.http.get<Page<Notice>>('/api/notifications', { params: { page, size } });
  }
  unreadCount(): Observable<{ unread: number }> {
    return this.http.get<{ unread: number }>('/api/notifications/unread-count');
  }
  markRead(id: number): Observable<Notice> {
    return this.http.patch<Notice>(`/api/notifications/${id}/read`, null);
  }
  markAllRead(): Observable<unknown> {
    return this.http.patch('/api/notifications/read-all', null);
  }
  statements(month: string): Observable<Statement[]> {
    return this.http.get<Statement[]>('/api/accounts/my-statements', { params: { month } });
  }
  telegramLink(): Observable<TelegramLink> {
    return this.http.get<TelegramLink>('/api/telegram/link');
  }
  telegramCode(): Observable<{ code: string; expiresInSeconds: number }> {
    return this.http.post<{ code: string; expiresInSeconds: number }>('/api/telegram/link-code', null);
  }
  telegramUnlink(): Observable<void> {
    return this.http.delete<void>('/api/telegram/link');
  }
}

export function errorMessage(error: unknown): string {
  if (error instanceof HttpErrorResponse) {
    if (typeof error.error?.detail === 'string') return error.error.detail;
    if (error.status === 0 || error.status >= 500) return 'Le service est momentanément indisponible. Réessayez dans un instant.';
    if (error.status === 403) return "Vous n'avez pas accès à cette information.";
  }
  return 'Une erreur inattendue est survenue. Réessayez.';
}
