import { ChangeDetectorRef, Component, OnInit, OnDestroy } from '@angular/core';
import { ActivatedRoute } from '@angular/router';
import { Subscription, interval } from 'rxjs';
import { switchMap, startWith } from 'rxjs/operators';
import { FormsModule } from '@angular/forms';
import { MatCardModule } from '@angular/material/card';
import { MatButtonModule } from '@angular/material/button';
import { MatSlideToggleModule, MatSlideToggleChange } from '@angular/material/slide-toggle';
import { MatDividerModule } from '@angular/material/divider';
import { MatChipsModule } from '@angular/material/chips';
import { MatTooltipModule } from '@angular/material/tooltip';
import { MatTableModule } from '@angular/material/table';
import { MatMenuModule } from '@angular/material/menu';
import { MatSelectModule } from '@angular/material/select';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { MatTabsModule } from '@angular/material/tabs';
import { AuthService } from '../../services/auth.service';
import { ApiService } from '../../services/api.service';
import { StatsService } from '../../services/stats.service';
import {
  GuildDetailResponse, GuildCommandState, GuildLogEntry, QueueTrack,
  StarboardConfig, StarboardSettingsUpdateRequest, GuildChannelInfo, GuildEmojiInfo,
  GuildVoiceChannelInfo,
} from '../../models/models';

const STARBOARD_PRESET_EMOJIS = ['⭐', '🌟', '💫', '✨', '🔥', '❤️', '👍'];

@Component({
  selector: 'app-guild-view',
  standalone: true,
  imports: [
    FormsModule, MatCardModule, MatButtonModule, MatSlideToggleModule,
    MatDividerModule, MatChipsModule, MatTooltipModule, MatTableModule,
    MatMenuModule, MatSelectModule, MatFormFieldModule, MatInputModule,
    MatTabsModule,
  ],
  templateUrl: './guild-view.component.html',
  styleUrl: './guild-view.component.scss',
})
export class GuildViewComponent implements OnInit, OnDestroy {
  detail: GuildDetailResponse | null = null;
  guildId = '';
  logColumns = ['command', 'user', 'time', 'status'];

  searchQuery = '';
  searchResults: QueueTrack[] = [];
  searching = false;
  searchError = false;
  searchAttempted = false;
  queueingIndex: number | null = null;
  movingIndex: number | null = null;

  voiceChannels: GuildVoiceChannelInfo[] = [];
  voiceChannelsLoaded = false;
  voiceChannelsLoading = false;
  selectedVoiceChannelId = '';
  connecting = false;

  starboard: StarboardConfig | null = null;
  starboardChannels: GuildChannelInfo[] = [];
  starboardEmojis: GuildEmojiInfo[] = [];
  starboardNewChannelName = '';
  starboardCreating = false;
  customEmojiInput = '';
  readonly starboardPresetEmojis = STARBOARD_PRESET_EMOJIS;

  private routeSub?: Subscription;
  private pollSub?: Subscription;

  constructor(
    private route: ActivatedRoute,
    readonly auth: AuthService,
    private api: ApiService,
    readonly stats: StatsService,
    private cdr: ChangeDetectorRef,
  ) {}

  ngOnInit(): void {
    this.routeSub = this.route.paramMap.subscribe(params => {
      this.guildId = params.get('id') ?? '';
      this.detail = null;
      this.starboard = null;
      this.startPolling();
      this.loadStarboard();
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
      next: d => {
        this.detail = d;
        if (!d.musicSession && !this.voiceChannelsLoaded && !this.voiceChannelsLoading) {
          this.loadVoiceChannels();
        }
      },
      error: err => console.error('guild detail error', err),
    });
  }

  loadVoiceChannels(): void {
    this.voiceChannelsLoading = true;
    this.api.getGuildVoiceChannels(this.guildId).subscribe({
      next: channels => {
        this.voiceChannels = channels;
        this.voiceChannelsLoaded = true;
        this.voiceChannelsLoading = false;
      },
      error: () => (this.voiceChannelsLoading = false),
    });
  }

  connectToVoice(): void {
    if (!this.selectedVoiceChannelId || this.connecting) return;
    this.connecting = true;
    this.api.connectGuildMusic(this.guildId, this.selectedVoiceChannelId).subscribe({
      next: () => {
        this.connecting = false;
        this.selectedVoiceChannelId = '';
        this.api.getGuildDetail(this.guildId).subscribe({ next: d => (this.detail = d) });
      },
      error: () => (this.connecting = false),
    });
  }

  toggleGuild(): void {
    this.api.toggleGuild(this.guildId).subscribe({
      next: r => { if (this.detail) this.detail = { ...this.detail, enabled: r.enabled }; },
    });
  }

  stopMusic(): void {
    this.api.stopGuildMusic(this.guildId).subscribe({
      next: () => (this.voiceChannelsLoaded = false),
    });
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

  searchMusic(): void {
    const query = this.searchQuery.trim();
    if (!query || this.searching) return;
    this.searching = true;
    this.searchError = false;
    this.searchResults = [];
    this.api.searchGuildMusic(this.guildId, query).subscribe({
      next: r => {
        this.searchResults = r.results;
        this.searching = false;
        this.searchAttempted = true;
        this.cdr.detectChanges();
      },
      error: () => {
        this.searchResults = [];
        this.searching = false;
        this.searchError = true;
        this.searchAttempted = true;
        this.cdr.detectChanges();
      },
    });
  }

  queueSearchResult(index: number): void {
    if (this.queueingIndex !== null) return;
    const query = this.searchQuery.trim();
    if (!query) return;
    this.queueingIndex = index;
    this.api.queueSearchResult(this.guildId, query, index).subscribe({
      next: () => {
        this.queueingIndex = null;
        this.searchResults = [];
        this.searchQuery = '';
        this.searchAttempted = false;
      },
      error: () => (this.queueingIndex = null),
    });
  }

  moveQueueTrack(index: number, direction: 'up' | 'down'): void {
    if (this.movingIndex !== null) return;
    this.movingIndex = index;
    this.api.moveQueueTrack(this.guildId, index, direction).subscribe({
      next: () => {
        this.movingIndex = null;
        if (this.detail) {
          const target = direction === 'up' ? index - 1 : index + 1;
          const queue = [...this.detail.queue];
          if (target >= 0 && target < queue.length) {
            [queue[index], queue[target]] = [queue[target], queue[index]];
            this.detail = { ...this.detail, queue };
          }
        }
      },
      error: () => (this.movingIndex = null),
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
  trackBySearchIdx(i: number, _: QueueTrack): number { return i; }
  trackByChannelId(_: number, c: GuildChannelInfo): string { return c.id; }
  trackByEmojiId(_: number, e: GuildEmojiInfo): string { return e.id; }
  trackByVoiceChannelId(_: number, c: GuildVoiceChannelInfo): string { return c.id; }

  private loadStarboard(): void {
    this.api.getStarboard(this.guildId).subscribe({
      next: s => {
        this.starboard = s;
        if (s.channelId) this.loadStarboardExtras();
      },
    });
  }

  private loadStarboardExtras(): void {
    this.api.getGuildChannelList(this.guildId).subscribe({ next: c => (this.starboardChannels = c) });
    this.api.getGuildEmojis(this.guildId).subscribe({ next: e => (this.starboardEmojis = e) });
  }

  createStarboard(): void {
    const name = this.starboardNewChannelName.trim();
    if (!name || this.starboardCreating) return;
    this.starboardCreating = true;
    this.api.createStarboard(this.guildId, name).subscribe({
      next: s => {
        this.starboard = s;
        this.starboardCreating = false;
        this.loadStarboardExtras();
      },
      error: () => (this.starboardCreating = false),
    });
  }

  private updateStarboard(patch: StarboardSettingsUpdateRequest): void {
    this.api.updateStarboardSettings(this.guildId, patch).subscribe({
      next: s => (this.starboard = s),
    });
  }

  onStarLimitChange(event: Event): void {
    const raw = Number((event.target as HTMLInputElement).value);
    const starLimit = Math.min(25, Math.max(1, Number.isFinite(raw) ? Math.round(raw) : 1));
    this.updateStarboard({ starLimit });
  }

  toggleAllowNsfw(e: MatSlideToggleChange): void { this.updateStarboard({ allowNsfw: e.checked }); }
  toggleShowJumpLink(e: MatSlideToggleChange): void { this.updateStarboard({ showJumpLink: e.checked }); }
  toggleAllowSelfStar(e: MatSlideToggleChange): void { this.updateStarboard({ allowSelfStar: e.checked }); }
  toggleLocked(e: MatSlideToggleChange): void { this.updateStarboard({ locked: e.checked }); }
  toggleAutoStar(e: MatSlideToggleChange): void { this.updateStarboard({ autoStar: e.checked }); }

  selectPresetEmoji(emoji: string): void {
    this.updateStarboard({ emojiUnicode: emoji });
  }

  selectCustomEmoji(emoji: GuildEmojiInfo): void {
    this.updateStarboard({
      emojiCustomId: emoji.id,
      emojiCustomName: emoji.name,
      emojiCustomAnimated: emoji.animated,
    });
  }

  submitCustomEmoji(): void {
    const value = this.customEmojiInput.trim();
    if (!value) return;
    this.updateStarboard({ emojiUnicode: value });
    this.customEmojiInput = '';
  }

  customEmojiUrl(s: StarboardConfig): string {
    return `https://cdn.discordapp.com/emojis/${s.emojiCustomId}.${s.emojiCustomAnimated ? 'gif' : 'png'}`;
  }

  onIgnoredChannelsChange(ids: string[]): void {
    this.updateStarboard({ ignoredChannelIds: ids });
  }
}

function pad(n: number): string { return String(n).padStart(2, '0'); }
