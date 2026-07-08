import { Injectable } from '@angular/core';
import { BehaviorSubject, Observable, of } from 'rxjs';
import { catchError, tap } from 'rxjs/operators';
import { ApiService } from './api.service';
import { MeResponse } from '../models/models';

@Injectable({ providedIn: 'root' })
export class AuthService {
  private userSubject = new BehaviorSubject<MeResponse | null>(null);
  user$ = this.userSubject.asObservable();

  constructor(private api: ApiService) {}

  loadUser$(): Observable<MeResponse | null> {
    return this.api.getMe().pipe(
      tap(user => this.userSubject.next(user)),
      catchError(() => {
        this.userSubject.next(null);
        return of(null);
      }),
    );
  }

  loadUser(): void {
    this.loadUser$().subscribe();
  }

  get user(): MeResponse | null {
    return this.userSubject.value;
  }

  get isAdmin(): boolean {
    return this.userSubject.value?.isAdmin ?? false;
  }

  avatarUrl(user: MeResponse): string {
    if (!user.avatar) return '';
    return `https://cdn.discordapp.com/avatars/${user.discordId}/${user.avatar}.png?size=64`;
  }
}
