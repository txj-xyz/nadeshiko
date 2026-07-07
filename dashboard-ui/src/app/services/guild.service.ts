import { Injectable } from '@angular/core';
import { BehaviorSubject } from 'rxjs';
import { ApiService } from './api.service';
import { GuildListItem } from '../models/models';

@Injectable({ providedIn: 'root' })
export class GuildService {
  private guildsSubject = new BehaviorSubject<GuildListItem[]>([]);
  guilds$ = this.guildsSubject.asObservable();

  constructor(private api: ApiService) {}

  reload(): void {
    this.api.getGuilds().subscribe({
      next: guilds => this.guildsSubject.next(guilds),
      error: err => console.error('Failed to load guilds', err),
    });
  }

  get botGuilds(): GuildListItem[] {
    return this.guildsSubject.value.filter(g => g.botPresent);
  }

  get inviteGuilds(): GuildListItem[] {
    return this.guildsSubject.value.filter(g => !g.botPresent);
  }
}
