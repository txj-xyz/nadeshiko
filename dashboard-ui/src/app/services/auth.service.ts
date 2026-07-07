import { Injectable } from '@angular/core';
import { BehaviorSubject } from 'rxjs';
import { ApiService } from './api.service';
import { MeResponse } from '../models/models';

@Injectable({ providedIn: 'root' })
export class AuthService {
  private userSubject = new BehaviorSubject<MeResponse | null>(null);
  user$ = this.userSubject.asObservable();

  constructor(private api: ApiService) {}

  loadUser(): void {
    this.api.getMe().subscribe({
      next: user => this.userSubject.next(user),
      error: () => {
        window.location.href = '/auth/discord';
      },
    });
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
