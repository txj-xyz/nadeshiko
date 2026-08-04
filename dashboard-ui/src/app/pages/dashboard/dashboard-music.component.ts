import { AsyncPipe } from '@angular/common';
import { Component, inject } from '@angular/core';
import { RouterLink } from '@angular/router';
import { map } from 'rxjs';
import { MatButtonModule } from '@angular/material/button';
import { MatTooltipModule } from '@angular/material/tooltip';
import { ApiService } from '../../services/api.service';
import { GuildService } from '../../services/guild.service';
import { StatsService } from '../../services/stats.service';
import { GuildMusicSessionInfo } from '../../models/models';

@Component({
  selector: 'app-dashboard-music',
  standalone: true,
  imports: [AsyncPipe, RouterLink, MatButtonModule, MatTooltipModule],
  templateUrl: './dashboard-music.component.html',
  styleUrl: './dashboard-music.component.scss',
})
export class DashboardMusicComponent {
  private api = inject(ApiService);
  private guildService = inject(GuildService);
  readonly stats = inject(StatsService);

  readonly guilds$ = this.guildService.guilds$.pipe(map(guilds => guilds.filter(guild => guild.botPresent)));
  readonly busyGuilds = new Set<string>();

  pause(session: GuildMusicSessionInfo): void {
    this.run(session.guildId, () => this.api.pauseGuildMusic(session.guildId).subscribe({
      next: result => { session.isPaused = result.isPaused; this.finish(session.guildId); },
      error: () => this.finish(session.guildId),
    }));
  }

  skip(session: GuildMusicSessionInfo): void {
    this.run(session.guildId, () => this.api.skipGuildMusic(session.guildId).subscribe({
      next: () => this.finish(session.guildId), error: () => this.finish(session.guildId),
    }));
  }

  stop(session: GuildMusicSessionInfo): void {
    this.run(session.guildId, () => this.api.stopGuildMusic(session.guildId).subscribe({
      next: () => this.finish(session.guildId), error: () => this.finish(session.guildId),
    }));
  }

  setVolume(session: GuildMusicSessionInfo, event: Event): void {
    const volume = Math.min(200, Math.max(1, Math.round(Number((event.target as HTMLInputElement).value))));
    this.run(session.guildId, () => this.api.updateMusicVolume(session.guildId, volume).subscribe({
      next: result => { session.volume = result.volume; this.finish(session.guildId); },
      error: () => this.finish(session.guildId),
    }));
  }

  sessionFor(guildId: string, sessions: GuildMusicSessionInfo[]): GuildMusicSessionInfo | undefined {
    return sessions.find(session => session.guildId === guildId);
  }

  progress(session: GuildMusicSessionInfo): number {
    return session.durationMs > 0 ? Math.min(100, session.positionMs / session.durationMs * 100) : 0;
  }

  private run(guildId: string, action: () => void): void {
    if (this.busyGuilds.has(guildId)) return;
    this.busyGuilds.add(guildId);
    action();
  }

  private finish(guildId: string): void {
    this.busyGuilds.delete(guildId);
  }
}
