import { Component, OnInit, OnDestroy } from '@angular/core';
import { RouterLink } from '@angular/router';
import { FormsModule } from '@angular/forms';
import { Subscription } from 'rxjs';
import { MatCardModule } from '@angular/material/card';
import { MatButtonModule } from '@angular/material/button';
import { MatSlideToggleModule, MatSlideToggleChange } from '@angular/material/slide-toggle';
import { MatDividerModule } from '@angular/material/divider';
import { MatChipsModule } from '@angular/material/chips';
import { MatTooltipModule } from '@angular/material/tooltip';
import { AuthService } from '../../services/auth.service';
import { StatsService } from '../../services/stats.service';
import { ApiService } from '../../services/api.service';
import {
  BotStats, GuildMusicSessionInfo, CommandInfo, GuildListItem, LogCategoryInfo,
  BroadcastResult, GuildChannelInfo,
} from '../../models/models';

// Discord hard-rejects message content over this length.
const MAX_BROADCAST_LENGTH = 2000;

@Component({
  selector: 'app-global-view',
  standalone: true,
  imports: [
    RouterLink, FormsModule,
    MatCardModule, MatButtonModule,
    MatSlideToggleModule, MatDividerModule, MatChipsModule, MatTooltipModule,
  ],
  templateUrl: './global-view.component.html',
  styleUrl: './global-view.component.scss',
})
export class GlobalViewComponent implements OnInit, OnDestroy {
  stats: BotStats | null = null;
  botGuilds: GuildListItem[] = [];
  bannedUserIds: string[] = [];
  banInputError = false;
  logWebhook: string | null = null;
  webhookSaving = false;
  webhookSaved = false;
  logCategories: LogCategoryInfo[] = [];

  broadcastMode: 'all' | 'guild' = 'all';
  broadcastMessage = '';
  broadcastGuildId = '';
  broadcastChannelId = '';
  broadcastChannels: GuildChannelInfo[] = [];
  broadcastChannelsLoading = false;
  broadcastSending = false;
  broadcastResults: BroadcastResult[] | null = null;
  broadcastSuccessMsg: string | null = null;
  broadcastError: string | null = null;

  private sub?: Subscription;

  constructor(
    readonly auth: AuthService,
    private statsService: StatsService,
    private api: ApiService,
  ) {}

  ngOnInit(): void {
    this.sub = this.statsService.stats$.subscribe(s => (this.stats = s));
    this.api.getAdminGuilds().subscribe({
      next: guilds => (this.botGuilds = guilds),
      error: () => { /* non-admins can't fetch; admin guard should prevent this */ },
    });
    this.api.getBans().subscribe({
      next: r => (this.bannedUserIds = r.bannedUserIds),
      error: () => { /* non-admins can't fetch; admin guard should prevent this */ },
    });
    this.api.getGlobalWebhook().subscribe({
      next: r => (this.logWebhook = r.url),
      error: () => { /* non-admins can't fetch; admin guard should prevent this */ },
    });
    this.api.getLogSettings().subscribe({
      next: cats => (this.logCategories = cats),
      error: () => { /* non-admins can't fetch; admin guard should prevent this */ },
    });
  }

  saveWebhook(url: string): void {
    this.webhookSaving = true;
    this.api.setGlobalWebhook(url.trim() || null).subscribe({
      next: r => {
        this.logWebhook = r.url;
        this.webhookSaving = false;
        this.webhookSaved = true;
        setTimeout(() => (this.webhookSaved = false), 2000);
      },
      error: () => { this.webhookSaving = false; },
    });
  }

  banUser(userId: string): void {
    const id = userId.trim();
    if (!/^\d{15,21}$/.test(id)) {
      this.banInputError = true;
      setTimeout(() => (this.banInputError = false), 2000);
      return;
    }
    this.api.banUser(id).subscribe({
      next: r => (this.bannedUserIds = r.bannedUserIds),
    });
  }

  unbanUser(userId: string): void {
    this.api.unbanUser(userId).subscribe({
      next: r => (this.bannedUserIds = r.bannedUserIds),
    });
  }

  ngOnDestroy(): void {
    this.sub?.unsubscribe();
  }

  setBroadcastMode(mode: 'all' | 'guild'): void {
    this.broadcastMode = mode;
    this.broadcastResults = null;
    this.broadcastError = null;
  }

  onBroadcastGuildChange(guildId: string): void {
    this.broadcastGuildId = guildId;
    this.broadcastChannelId = '';
    this.broadcastChannels = [];
    if (!guildId) return;
    this.broadcastChannelsLoading = true;
    this.api.getGuildChannels(guildId).subscribe({
      next: channels => { this.broadcastChannels = channels; this.broadcastChannelsLoading = false; },
      error: () => { this.broadcastChannelsLoading = false; },
    });
  }

  get broadcastSuccessCount(): number {
    return this.broadcastResults?.filter(r => r.success).length ?? 0;
  }

  get broadcastFailures(): BroadcastResult[] {
    return this.broadcastResults?.filter(r => !r.success) ?? [];
  }

  sendBroadcast(): void {
    const message = this.broadcastMessage.trim();
    if (!message || message.length > MAX_BROADCAST_LENGTH) return;
    if (this.broadcastMode === 'guild' && (!this.broadcastGuildId || !this.broadcastChannelId)) return;

    this.broadcastSending = true;
    this.broadcastResults = null;
    this.broadcastSuccessMsg = null;
    this.broadcastError = null;

    if (this.broadcastMode === 'all') {
      this.api.broadcastToAll(message).subscribe({
        next: r => {
          this.broadcastResults = r.results;
          this.broadcastSending = false;
          this.broadcastMessage = '';
        },
        error: () => {
          this.broadcastSending = false;
          this.broadcastError = 'Failed to send broadcast';
        },
      });
    } else {
      this.api.broadcastToGuildChannel(this.broadcastGuildId, this.broadcastChannelId, message).subscribe({
        next: r => {
          this.broadcastSending = false;
          if (r.ok) {
            this.broadcastMessage = '';
            this.broadcastSuccessMsg = 'Message sent';
            setTimeout(() => (this.broadcastSuccessMsg = null), 3000);
          } else {
            this.broadcastError = r.error ?? 'Failed to send message';
          }
        },
        error: e => {
          this.broadcastSending = false;
          this.broadcastError = e?.error?.error ?? 'Failed to send message';
        },
      });
    }
  }

  trackByChannelId(_: number, c: GuildChannelInfo): string { return c.id; }
  trackByBroadcastGuildId(_: number, r: BroadcastResult): string { return r.guildId; }

  get broadcastOverLimit(): boolean {
    return this.broadcastMessage.length > MAX_BROADCAST_LENGTH;
  }

  get broadcastMaxLength(): number { return MAX_BROADCAST_LENGTH; }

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

  toggleLogCategory(cat: LogCategoryInfo, event: MatSlideToggleChange): void {
    event.source.disabled = true;
    this.api.toggleLogCategory(cat.name).subscribe({
      next: r => { cat.enabled = r.enabled; event.source.disabled = false; },
      error: () => { event.source.checked = !event.checked; event.source.disabled = false; },
    });
  }

  trackByName(_: number, c: CommandInfo): string { return c.name; }
  trackByGuildId(_: number, s: GuildMusicSessionInfo): string { return s.guildId; }
  trackByCatName(_: number, c: LogCategoryInfo): string { return c.name; }
}

function pad(n: number): string { return String(n).padStart(2, '0'); }
