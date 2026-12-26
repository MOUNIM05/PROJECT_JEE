import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { CreditForm } from './credit-form';

describe('dépôt de crédit', () => {
  function setup() {
    TestBed.configureTestingModule({ providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()] });
    const fixture = TestBed.createComponent(CreditForm);
    fixture.detectChanges();
    const page: HTMLElement = fixture.nativeElement;
    const fill = (id: string, value: string) => {
      const field = page.querySelector<HTMLInputElement>('#' + id)!;
      field.value = value;
      field.dispatchEvent(new Event('input'));
    };
    const submit = (amount: string, months: string) => {
      fill('amount', amount); fill('months', months);
      page.querySelector('form')!.dispatchEvent(new Event('submit'));
      fixture.detectChanges();
    };
    return { fixture, page, submit, server: TestBed.inject(HttpTestingController) };
  }

  it('refuse les saisies invalides', () => {
    const { page, submit } = setup();
    for (const [amount, months] of [['0', '12'], ['-5', '12'], ['10.123', '12'], ['abc', '12'], ['100', '0'], ['100', '361'], ['100', '2.5'], ['', '']]) {
      submit(amount, months);
      expect(page.querySelector('form'), `${amount} / ${months}`).not.toBeNull();
    }
  });

  it('n’envoie la demande qu’après confirmation et réutilise la clé après une erreur', () => {
    const { fixture, page, submit, server } = setup();
    submit('25 000,50', '24');
    expect(page.textContent).toContain('24 mois');
    server.expectNone('/api/credits');
    const confirm = () => { (page.querySelector('button.primary') as HTMLButtonElement).click(); return server.expectOne('/api/credits'); };
    const first = confirm();
    expect(first.request.body).toEqual({ amount: 25000.5, durationMonths: 24, channel: 'ANGULAR' });
    const key = first.request.headers.get('Idempotency-Key');
    first.flush({ detail: 'Indisponible' }, { status: 503, statusText: 'KO' });
    fixture.detectChanges();
    expect(page.textContent).toContain('Indisponible');
    const second = confirm();
    expect(second.request.headers.get('Idempotency-Key')).toBe(key);
    second.flush({ reference: 'CR-1', status: 'EN_ATTENTE' });
    fixture.detectChanges();
    expect(page.textContent).toContain('CR-1');
  });
});
