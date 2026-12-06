import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable, catchError, map, of, startWith } from 'rxjs';

export interface SystemInfo {
  readonly product: string;
  readonly platformVersion: string;
  readonly retentionMode: string;
}

export type SystemState =
  | { readonly status: 'loading' }
  | { readonly status: 'ok'; readonly info: SystemInfo }
  | { readonly status: 'offline' };

@Injectable({ providedIn: 'root' })
export class SystemService {
  private readonly http = inject(HttpClient);

  /** backend connection state, errors become a readable state and never an exception */
  state(): Observable<SystemState> {
    return this.http.get<SystemInfo>('/api/v1/system').pipe(
      map((info): SystemState => ({ status: 'ok', info })),
      catchError(() => of<SystemState>({ status: 'offline' })),
      startWith<SystemState>({ status: 'loading' }),
    );
  }
}
