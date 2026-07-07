import { Injectable, OnDestroy } from '@angular/core';
import { BehaviorSubject, Subject } from 'rxjs';
import { BotStats } from '../models/models';

@Injectable({ providedIn: 'root' })
export class StatsService implements OnDestroy {
  private ws: WebSocket | null = null;
  private statsSubject = new Subject<BotStats>();
  private connectedSubject = new BehaviorSubject<boolean>(false);

  stats$ = this.statsSubject.asObservable();
  connected$ = this.connectedSubject.asObservable();

  connect(): void {
    if (this.ws) return;
    const proto = location.protocol === 'https:' ? 'wss' : 'ws';
    this.ws = new WebSocket(`${proto}://${location.host}/ws/stats`);

    this.ws.onopen = () => this.connectedSubject.next(true);
    this.ws.onmessage = e => {
      try { this.statsSubject.next(JSON.parse(e.data)); } catch { /* ignore */ }
    };
    this.ws.onclose = () => {
      this.connectedSubject.next(false);
      this.ws = null;
      setTimeout(() => this.connect(), 3000);
    };
    this.ws.onerror = () => this.ws?.close();
  }

  ngOnDestroy(): void {
    this.ws?.close();
  }
}
