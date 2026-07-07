import { Component, OnInit, OnDestroy } from '@angular/core';
import { Subscription } from 'rxjs';
import { MatCardModule } from '@angular/material/card';
import { MatIconModule } from '@angular/material/icon';
import { MatButtonModule } from '@angular/material/button';
import { MatSlideToggleModule, MatSlideToggleChange } from '@angular/material/slide-toggle';
import { MatDividerModule } from '@angular/material/divider';
import { MatChipsModule } from '@angular/material/chips';
import { MatTooltipModule } from '@angular/material/tooltip';
import { AuthService } from '../../services/auth.service';
import { StatsService } from '../../services/stats.service';
import { ApiService } from '../../services/api.service';
import { BotStats, GuildMusicSessionInfo, CommandInfo } from '../../models/models';

@Component({
  selector: 'app-global-view',
  standalone: true,
  imports: [
    MatCardModule, MatIconModule, MatButtonModule,
    MatSlideToggleModule, MatDividerModule, MatChipsModule, MatTooltipModule,
  ],
  templateUrl: './global-view.component.html',
  styleUrl: './global-view.component.scss',
})
export class GlobalViewComponent implements OnInit, OnDestroy {
  stats: BotStats | null = null;
  private sub?: Subscription;

  constructor(
    readonly auth: AuthService,
    private statsService: StatsService,
    private api: ApiService,
  ) {}

  ngOnInit(): void {
    this.sub = this.statsService.stats$.subscribe(s => (this.stats = s));
  }

  ngOnDestroy(): void {
    this.sub?.unsubscribe();
  }

  get uptimeLabel(): string {
    const s = this.stats?.uptimeSeconds ?? 0;
    const d = Math.floor(s / 86400), h = Math.floor((s % 86400) / 3600), m = Math.floor((s % 3600) / 60);
    if (d > 0) return `${d}d ${h}h`;
    if (h > 0) return `${h}h ${m}m`;
    return `${m}m ${s % 60}s`;
  }

  formatDuration(ms: number): string {
    if (!ms) return '—';
    const s = Math.floor(ms / 1000), m = Math.floor(s / 60), h = Math.floor(m / 60);
    return h > 0 ? `${h}:${pad(m % 60)}:${pad(s % 60)}` : `${m}:${pad(s % 60)}`;
  }

  progressPct(session: GuildMusicSessionInfo): number {
    if (!session.durationMs) return 0;
    return Math.min(100, (session.positionMs / session.durationMs) * 100);
  }

  toggleMusic(event: MatSlideToggleChange): void {
    event.source.disabled = true;
    this.api.toggleGlobalMusic().subscribe({
      next: () => { event.source.disabled = false; },
      error: () => { event.source.checked = !event.checked; event.source.disabled = false; },
    });
  }

  toggleCommand(cmd: CommandInfo, event: MatSlideToggleChange): void {
    event.source.disabled = true;
    this.api.toggleGlobalCommand(cmd.name).subscribe({
      next: () => { event.source.disabled = false; },
      error: () => { event.source.checked = !event.checked; event.source.disabled = false; },
    });
  }

  trackByName(_: number, c: CommandInfo): string { return c.name; }
  trackByGuildId(_: number, s: GuildMusicSessionInfo): string { return s.guildId; }
}

function pad(n: number): string { return String(n).padStart(2, '0'); }
