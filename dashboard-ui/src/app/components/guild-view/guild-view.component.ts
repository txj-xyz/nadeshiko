import { Component, OnInit, OnDestroy } from '@angular/core';
import { ActivatedRoute } from '@angular/router';
import { Subscription, interval } from 'rxjs';
import { switchMap, startWith } from 'rxjs/operators';
import { MatCardModule } from '@angular/material/card';
import { MatButtonModule } from '@angular/material/button';
import { MatSlideToggleModule, MatSlideToggleChange } from '@angular/material/slide-toggle';
import { MatDividerModule } from '@angular/material/divider';
import { MatChipsModule } from '@angular/material/chips';
import { MatTooltipModule } from '@angular/material/tooltip';
import { MatTableModule } from '@angular/material/table';
import { AuthService } from '../../services/auth.service';
import { ApiService } from '../../services/api.service';
import { StatsService } from '../../services/stats.service';
import { GuildDetailResponse, GuildCommandState, GuildLogEntry, QueueTrack } from '../../models/models';

@Component({
  selector: 'app-guild-view',
  standalone: true,
  imports: [
    MatCardModule, MatButtonModule, MatSlideToggleModule,
    MatDividerModule, MatChipsModule, MatTooltipModule, MatTableModule,
  ],
  templateUrl: './guild-view.component.html',
  styleUrl: './guild-view.component.scss',
})
export class GuildViewComponent implements OnInit, OnDestroy {
  detail: GuildDetailResponse | null = null;
  guildId = '';
  logColumns = ['command', 'user', 'time', 'status'];

  private routeSub?: Subscription;
  private pollSub?: Subscription;

  constructor(
    private route: ActivatedRoute,
    readonly auth: AuthService,
    private api: ApiService,
    readonly stats: StatsService,
  ) {}

  ngOnInit(): void {
    this.routeSub = this.route.paramMap.subscribe(params => {
      this.guildId = params.get('id') ?? '';
      this.detail = null;
      this.startPolling();
    });
  }

  ngOnDestroy(): void {
    this.routeSub?.unsubscribe();
    this.pollSub?.unsubscribe();
  }

  private startPolling(): void {
    this.pollSub?.unsubscribe();
    this.pollSub = interval(3000).pipe(
      startWith(0),
      switchMap(() => this.api.getGuildDetail(this.guildId)),
    ).subscribe({
      next: d => (this.detail = d),
      error: err => console.error('guild detail error', err),
    });
  }

  toggleGuild(): void {
    this.api.toggleGuild(this.guildId).subscribe({
      next: r => { if (this.detail) this.detail = { ...this.detail, enabled: r.enabled }; },
    });
  }

  stopMusic(): void {
    this.api.stopGuildMusic(this.guildId).subscribe();
  }

  pauseMusic(): void {
    this.api.pauseGuildMusic(this.guildId).subscribe({
      next: r => {
        if (this.detail?.musicSession) {
          this.detail = {
            ...this.detail,
            musicSession: { ...this.detail.musicSession, isPaused: r.isPaused },
          };
        }
      },
    });
  }

  skipTrack(): void {
    this.api.skipGuildMusic(this.guildId).subscribe();
  }

  removeQueueTrack(index: number): void {
    this.api.removeQueueTrack(this.guildId, index).subscribe({
      next: () => {
        if (this.detail) {
          this.detail = {
            ...this.detail,
            queue: this.detail.queue.filter((_, i) => i !== index),
          };
        }
      },
    });
  }


  toggleCommand(cmd: GuildCommandState, event: MatSlideToggleChange): void {
    event.source.disabled = true;
    this.api.toggleGuildCommand(this.guildId, cmd.name).subscribe({
      next: r => {
        if (this.detail) {
          this.detail = {
            ...this.detail,
            commands: this.detail.commands.map(c =>
              c.name === cmd.name ? { ...c, guildEnabled: r.guildEnabled } : c
            ),
          };
        }
        event.source.disabled = false;
      },
      error: () => {
        event.source.checked = !event.checked;
        event.source.disabled = false;
      },
    });
  }

  formatDuration(ms: number): string {
    if (!ms) return '—';
    const s = Math.floor(ms / 1000), m = Math.floor(s / 60), h = Math.floor(m / 60);
    return h > 0 ? `${h}:${pad(m % 60)}:${pad(s % 60)}` : `${m}:${pad(s % 60)}`;
  }

  progressPct(pos: number, dur: number): number {
    return dur > 0 ? Math.min(100, (pos / dur) * 100) : 0;
  }

  timeAgo(epochSec: number): string {
    const diff = Math.floor(Date.now() / 1000) - epochSec;
    if (diff < 60) return `${diff}s ago`;
    if (diff < 3600) return `${Math.floor(diff / 60)}m ago`;
    if (diff < 86400) return `${Math.floor(diff / 3600)}h ago`;
    return `${Math.floor(diff / 86400)}d ago`;
  }

  cmdEffective(cmd: GuildCommandState): boolean {
    return cmd.globallyEnabled && cmd.guildEnabled;
  }

  trackByName(_: number, c: GuildCommandState): string { return c.name; }
  trackByIdx(i: number, _: GuildLogEntry): number { return i; }
  trackByQueueIdx(i: number, _: QueueTrack): number { return i; }
}

function pad(n: number): string { return String(n).padStart(2, '0'); }
