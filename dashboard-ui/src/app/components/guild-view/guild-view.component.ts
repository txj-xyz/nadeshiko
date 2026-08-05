import { ChangeDetectorRef, Component, OnInit, OnDestroy } from '@angular/core';
import { ActivatedRoute } from '@angular/router';
import { Observable, Subscription, interval } from 'rxjs';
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
import { AuthService } from '../../services/auth.service';
import { ApiService } from '../../services/api.service';
import { StatsService } from '../../services/stats.service';
import {
  GuildDetailResponse, GuildCommandState, GuildLogEntry, QueueTrack,
  StarboardConfig, StarboardSettingsUpdateRequest, GuildChannelInfo, GuildEmojiInfo,
  GuildVoiceChannelInfo, MusicSettings, MusicSettingsUpdateRequest,
  NicknameResponse, AutomodConfig, AutomodSettingsUpdateRequest, AutomodAction,
  MusicQueueAction,
} from '../../models/models';

const STARBOARD_PRESET_EMOJIS = ['⭐', '🌟', '💫', '✨', '🔥', '❤️', '👍'];

@Component({
  selector: 'app-guild-view',
  standalone: true,
  imports: [
    FormsModule, MatCardModule, MatButtonModule, MatSlideToggleModule,
    MatDividerModule, MatChipsModule, MatTooltipModule, MatTableModule,
    MatMenuModule, MatSelectModule, MatFormFieldModule, MatInputModule,
  ],
  templateUrl: './guild-view.component.html',
  styleUrl: './guild-view.component.scss',
})
export class GuildViewComponent implements OnInit, OnDestroy {
  detail: GuildDetailResponse | null = null;
  guildId = '';
  logColumns = ['command', 'source', 'user', 'time', 'status'];

  activeSection: 'general' | 'music' | 'commands' | 'automod' | 'starboard' | 'activity' = 'general';

  nickname = '';
  nicknameLoaded = false;
  savingNickname = false;
  nicknameError: string | null = null;
  nicknameSaved = false;

  automod: AutomodConfig | null = null;
  automodChannels: GuildChannelInfo[] = [];
  automodBannedWordsInput = '';
  automodIgnoredChannelIds: string[] = [];
  automodChannelToAdd = '';
  automodIgnoredUsersInput = '';
  savingAutomod = false;
  automodError: string | null = null;
  automodSaved = false;

  searchQuery = '';
  searchResults: QueueTrack[] = [];
  searchPlaylist: { name: string; trackCount: number } | null = null;
  showPlaylistTracks = false;
  searching = false;
  searchError = false;
  searchAttempted = false;
  playlistAddedMessage: string | null = null;
  pendingSearchAction: { index: number; action: MusicQueueAction } | null = null;
  movingIndex: number | null = null;
  clearingQueue = false;

  voiceChannels: GuildVoiceChannelInfo[] = [];
  voiceChannelsLoaded = false;
  voiceChannelsLoading = false;
  selectedVoiceChannelId = '';
  connecting = false;
  pausing = false;
  startingQueue = false;
  skipping = false;
  stopping = false;

  musicSettings: MusicSettings | null = null;
  savingMusicSettings = false;
  settingVolume = false;
  togglingLoop = false;
  togglingGuild = false;

  starboard: StarboardConfig | null = null;
  starboardChannels: GuildChannelInfo[] = [];
  starboardEmojis: GuildEmojiInfo[] = [];
  starboardNewChannelName = '';
  starboardCreating = false;
  customEmojiInput = '';
  starboardChannelToAdd = '';
  readonly starboardPresetEmojis = STARBOARD_PRESET_EMOJIS;

  private routeSub?: Subscription;
  private pollSub?: Subscription;
  private volumeTimer?: ReturnType<typeof setTimeout>;
  private playlistMessageTimer?: ReturnType<typeof setTimeout>;
  private volumeRevision = 0;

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
      const requestedSection = params.get('section');
      this.activeSection = this.isGuildSection(requestedSection) ? requestedSection : 'general';
      this.starboard = null;
      this.musicSettings = null;
      this.nicknameLoaded = false;
      this.automod = null;
      this.startPolling();
      this.loadStarboard();
      this.loadMusicSettings();
      this.loadNickname();
      this.loadAutomod();
      this.loadAutomodChannels();
    });
  }

  private isGuildSection(value: string | null): value is GuildViewComponent['activeSection'] {
    return value === 'general' || value === 'music' || value === 'commands' ||
      value === 'automod' || value === 'starboard' || value === 'activity';
  }

  private loadNickname(): void {
    this.api.getGuildNickname(this.guildId).subscribe({
      next: r => {
        this.nickname = r.nickname ?? '';
        this.nicknameLoaded = true;
      },
      error: () => {
        this.nicknameLoaded = true;
        this.nicknameError = 'Could not load the bot nickname.';
      },
    });
  }

  saveNickname(): void {
    if (this.savingNickname || this.nickname.length > 32) return;
    this.savingNickname = true;
    this.nicknameError = null;
    this.nicknameSaved = false;
    const value = this.nickname.trim() || null;
    this.api.updateGuildNickname(this.guildId, value).subscribe({
      next: (r: NicknameResponse) => {
        this.nickname = r.nickname ?? '';
        this.savingNickname = false;
        this.nicknameSaved = true;
      },
      error: () => {
        this.savingNickname = false;
        this.nicknameError = 'Nickname update failed. Check that the bot can manage its nickname.';
      },
    });
  }

  private loadAutomod(): void {
    this.api.getAutomod(this.guildId).subscribe({
      next: config => this.applyAutomod(config, false),
      error: () => (this.automodError = 'Could not load automod settings.'),
    });
  }

  private loadAutomodChannels(): void {
    this.api.getGuildChannelList(this.guildId).subscribe({
      next: channels => (this.automodChannels = channels),
    });
  }

  private applyAutomod(config: AutomodConfig, saved = true): void {
    this.automod = config;
    this.automodBannedWordsInput = config.bannedWords.join('\n');
    this.automodIgnoredChannelIds = [...config.ignoredChannelIds];
    this.automodIgnoredUsersInput = config.ignoredUserIds.join('\n');
    this.savingAutomod = false;
    this.automodSaved = saved;
  }

  updateAutomodSettings(patch: AutomodSettingsUpdateRequest): void {
    if (this.savingAutomod) return;
    this.savingAutomod = true;
    this.automodError = null;
    this.automodSaved = false;
    this.api.updateAutomodSettings(this.guildId, patch).subscribe({
      next: config => this.applyAutomod(config),
      error: () => {
        this.savingAutomod = false;
        this.automodError = 'Could not save automod settings.';
      },
    });
  }

  onAutomodNumberChange(field: 'mentionSpamThreshold' | 'capsSpamThreshold' | 'timeoutSeconds', event: Event): void {
    const value = Math.round(Number((event.target as HTMLInputElement).value));
    if (!Number.isFinite(value)) return;
    this.updateAutomodSettings({ [field]: value });
  }

  onAutomodActionChange(action: AutomodAction): void {
    this.updateAutomodSettings({ action });
  }

  saveAutomodBannedWords(): void {
    if (this.savingAutomod) return;
    const words = [...new Set(this.automodBannedWordsInput
      .split(/[\n,]+/)
      .map(word => word.trim())
      .filter(Boolean))];
    if (words.length > 100) {
      this.automodError = 'Use at most 100 banned words or phrases.';
      return;
    }
    this.saveAutomodCollection(this.api.updateAutomodBannedWords(this.guildId, words));
  }

  saveAutomodIgnoredChannels(): void {
    if (this.savingAutomod) return;
    this.saveAutomodCollection(
      this.api.updateAutomodIgnoredChannels(this.guildId, this.automodIgnoredChannelIds),
    );
  }

  addAutomodIgnoredChannel(channelId: string): void {
    if (channelId && !this.automodIgnoredChannelIds.includes(channelId)) {
      this.automodIgnoredChannelIds = [...this.automodIgnoredChannelIds, channelId];
      this.automodSaved = false;
    }
    this.automodChannelToAdd = '';
  }

  removeAutomodIgnoredChannel(channelId: string): void {
    this.automodIgnoredChannelIds = this.automodIgnoredChannelIds.filter(id => id !== channelId);
    this.automodSaved = false;
  }

  channelName(channelId: string, channels: GuildChannelInfo[] = this.automodChannels): string {
    return channels.find(channel => channel.id === channelId)?.name ?? channelId;
  }

  saveAutomodIgnoredUsers(): void {
    if (this.savingAutomod) return;
    const ids = [...new Set(this.automodIgnoredUsersInput.match(/\d{17,20}/g) ?? [])];
    if (this.automodIgnoredUsersInput.trim() && ids.length === 0) {
      this.automodError = 'Enter Discord user IDs or paste user mentions.';
      return;
    }
    this.saveAutomodCollection(this.api.updateAutomodIgnoredUsers(this.guildId, ids));
  }

  private saveAutomodCollection(request: Observable<AutomodConfig>): void {
    this.savingAutomod = true;
    this.automodError = null;
    this.automodSaved = false;
    request.subscribe({
      next: config => this.applyAutomod(config),
      error: () => {
        this.savingAutomod = false;
        this.automodError = 'Could not save the automod list.';
      },
    });
  }

  private loadMusicSettings(): void {
    this.api.getMusicSettings(this.guildId).subscribe({
      next: s => (this.musicSettings = s),
    });
  }

  onAutoDisconnectChange(event: Event): void {
    const raw = Number((event.target as HTMLInputElement).value);
    const minutes = Math.min(60, Math.max(1, Number.isFinite(raw) ? Math.round(raw) : 5));
    this.updateMusicSettings({ autoDisconnectMinutes: minutes });
  }

  toggleAlwaysOn(event: MatSlideToggleChange): void {
    this.updateMusicSettings({ alwaysOn: event.checked });
  }

  togglePlaylists(event: MatSlideToggleChange): void {
    this.updateMusicSettings({ allowPlaylists: event.checked });
  }

  onDefaultVolumeChange(event: Event): void {
    const raw = Number((event.target as HTMLInputElement).value);
    const volume = Math.min(200, Math.max(1, Number.isFinite(raw) ? Math.round(raw) : 100));
    this.updateMusicSettings({ defaultVolume: volume });
  }

  onMaxQueueSizeChange(event: Event): void {
    const raw = Number((event.target as HTMLInputElement).value);
    const maxQueueSize = Math.min(5000, Math.max(10, Number.isFinite(raw) ? Math.round(raw) : 5000));
    this.updateMusicSettings({ maxQueueSize });
  }

  setMusicVolume(volume: number): void {
    if (!this.detail?.musicSession) return;
    const normalized = Math.min(200, Math.max(1, Math.round(volume)));
    this.settingVolume = true;
    this.detail.musicSession.volume = normalized;
    const revision = ++this.volumeRevision;
    if (this.volumeTimer) clearTimeout(this.volumeTimer);
    this.volumeTimer = setTimeout(() => {
      this.api.updateMusicVolume(this.guildId, normalized).subscribe({
        next: response => {
          if (revision !== this.volumeRevision) return;
          if (this.detail?.musicSession) this.detail.musicSession.volume = response.volume;
          this.settingVolume = false;
        },
        error: () => {
          if (revision === this.volumeRevision) this.settingVolume = false;
        },
      });
    }, 80);
  }

  onMusicVolumeInput(event: Event): void {
    this.setMusicVolume(Number((event.target as HTMLInputElement).value));
  }

  toggleLoop(): void {
    if (this.togglingLoop || !this.detail?.musicSession) return;
    this.togglingLoop = true;
    this.api.toggleMusicLoop(this.guildId).subscribe({
      next: response => {
        if (this.detail?.musicSession) this.detail.musicSession.looping = response.looping;
        this.togglingLoop = false;
      },
      error: () => (this.togglingLoop = false),
    });
  }

  private updateMusicSettings(patch: MusicSettingsUpdateRequest): void {
    this.savingMusicSettings = true;
    this.api.updateMusicSettings(this.guildId, patch).subscribe({
      next: s => {
        this.musicSettings = s;
        this.savingMusicSettings = false;
      },
      error: () => (this.savingMusicSettings = false),
    });
  }

  ngOnDestroy(): void {
    this.routeSub?.unsubscribe();
    this.pollSub?.unsubscribe();
    if (this.volumeTimer) clearTimeout(this.volumeTimer);
    if (this.playlistMessageTimer) clearTimeout(this.playlistMessageTimer);
  }

  private startPolling(): void {
    this.pollSub?.unsubscribe();
    this.pollSub = interval(3000).pipe(
      startWith(0),
      switchMap(() => this.api.getGuildDetail(this.guildId)),
    ).subscribe({
      next: d => {
        if (this.settingVolume && d.musicSession && this.detail?.musicSession) {
          d.musicSession.volume = this.detail.musicSession.volume;
        }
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
    if (this.togglingGuild) return;
    this.togglingGuild = true;
    this.api.toggleGuild(this.guildId).subscribe({
      next: r => {
        this.togglingGuild = false;
        if (this.detail) this.detail = { ...this.detail, enabled: r.enabled };
      },
      error: () => (this.togglingGuild = false),
    });
  }

  stopMusic(): void {
    if (this.stopping) return;
    this.stopping = true;
    this.api.stopGuildMusic(this.guildId).subscribe({
      next: () => {
        this.stopping = false;
        this.voiceChannelsLoaded = false;
        // Stopping is unconditional and instantaneous server-side — reflect that
        // immediately instead of leaving the old "now playing" card up for up to
        // 3s until the next poll tick happens to land.
        if (this.detail) {
          this.detail = { ...this.detail, musicSession: null, queue: [] };
        }
      },
      error: () => (this.stopping = false),
    });
  }

  pauseMusic(): void {
    if (this.pausing) return;
    this.pausing = true;
    this.api.pauseGuildMusic(this.guildId).subscribe({
      next: r => {
        this.pausing = false;
        if (this.detail?.musicSession) {
          this.detail = {
            ...this.detail,
            musicSession: { ...this.detail.musicSession, isPaused: r.isPaused },
          };
        }
      },
      error: () => (this.pausing = false),
    });
  }

  skipTrack(): void {
    if (this.skipping) return;
    this.skipping = true;
    this.api.skipGuildMusic(this.guildId).subscribe({
      next: () => {
        // Skip changes which track is playing, but the response doesn't say what
        // the new one is — fetch immediately rather than leaving the stale track
        // on screen until the next scheduled poll tick.
        this.api.getGuildDetail(this.guildId).subscribe({
          next: d => {
            this.detail = d;
            this.skipping = false;
          },
          error: () => (this.skipping = false),
        });
      },
      error: () => (this.skipping = false),
    });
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

  clearQueue(): void {
    if (this.clearingQueue || !this.detail || this.detail.queue.length === 0) return;
    this.clearingQueue = true;
    this.api.clearQueue(this.guildId).subscribe({
      next: () => {
        this.clearingQueue = false;
        if (this.detail) {
          this.detail = { ...this.detail, queue: [] };
        }
      },
      error: () => (this.clearingQueue = false),
    });
  }

  get isUrlQuery(): boolean {
    return /^https?:\/\//i.test(this.searchQuery.trim());
  }

  submitSearch(): void {
    this.searchMusic();
  }

  searchMusic(): void {
    const query = this.searchQuery.trim();
    if (!query || this.searching) return;
    this.searching = true;
    this.searchError = false;
    this.searchResults = [];
    this.searchPlaylist = null;
    this.showPlaylistTracks = false;
    this.playlistAddedMessage = null;
    this.api.searchGuildMusic(this.guildId, query).subscribe({
      next: r => {
        this.searchResults = r.results;
        this.searchPlaylist = r.playlist;
        this.showPlaylistTracks = false;
        this.searching = false;
        this.searchAttempted = true;
        this.cdr.detectChanges();
      },
      error: () => {
        this.searchResults = [];
        this.searchPlaylist = null;
        this.showPlaylistTracks = false;
        this.searching = false;
        this.searchError = true;
        this.searchAttempted = true;
        this.cdr.detectChanges();
      },
    });
  }

  queueSearchResult(index: number, action: MusicQueueAction): void {
    if (this.pendingSearchAction !== null) return;
    const query = this.searchQuery.trim();
    if (!query) return;
    this.pendingSearchAction = { index, action };
    this.api.queueSearchResult(this.guildId, query, index, action).subscribe({
      next: response => {
        this.pendingSearchAction = null;
        this.playlistAddedMessage = action === 'PLAY_NOW'
          ? `Playing ${response.track.title}`
          : `Added ${response.track.title} to the queue`;
        if (this.detail?.musicSession) {
          if (action === 'PLAY_NOW') {
            this.detail.musicSession = {
              ...this.detail.musicSession,
              currentTrack: response.track.title,
              currentTrackArtwork: response.track.artworkUrl,
              durationMs: response.track.durationMs,
              positionMs: 0,
              isPaused: false,
            };
          } else {
            this.detail.queue = [...this.detail.queue, response.track];
            this.detail.musicSession.queueSize = this.detail.queue.length;
          }
        }
        if (action === 'PLAY_NOW') {
          this.searchResults = [];
          this.searchQuery = '';
          this.searchAttempted = false;
        }
      },
      error: () => (this.pendingSearchAction = null),
    });
  }

  queueEntirePlaylist(): void {
    if (this.pendingSearchAction !== null || !this.searchPlaylist) return;
    const query = this.searchQuery.trim();
    if (!query) return;
    this.pendingSearchAction = { index: -1, action: 'QUEUE_PLAYLIST' };
    this.api.queuePlaylist(this.guildId, query).subscribe({
      next: response => {
        this.pendingSearchAction = null;
        const total = this.searchPlaylist?.trackCount ?? response.queuedCount;
        const truncated = response.queuedCount < total;
        this.playlistAddedMessage = truncated
          ? `Added ${response.queuedCount} of ${total} playlist tracks — the queue limit was reached`
          : `Added all ${response.queuedCount} playlist tracks to the queue`;
        if (this.playlistMessageTimer) clearTimeout(this.playlistMessageTimer);
        this.playlistMessageTimer = setTimeout(() => {
          this.playlistAddedMessage = null;
          this.cdr.detectChanges();
        }, 5000);
        this.searchQuery = '';
        this.searchResults = [];
        this.searchPlaylist = null;
        this.showPlaylistTracks = false;
        this.searchAttempted = false;
        // The search response intentionally shows only a short preview, while this
        // action can enqueue thousands of tracks. Reload the authoritative queue so
        // the visible list and count update immediately and completely.
        this.api.getGuildDetail(this.guildId).subscribe({ next: detail => (this.detail = detail) });
      },
      error: () => {
        this.pendingSearchAction = null;
        this.playlistAddedMessage = 'Could not add the playlist — check the queue limit and playlist settings';
      },
    });
  }

  startQueue(): void {
    if (this.startingQueue) return;
    this.startingQueue = true;
    this.api.startGuildMusicQueue(this.guildId).subscribe({
      next: () => {
        this.startingQueue = false;
        this.api.getGuildDetail(this.guildId).subscribe({ next: detail => (this.detail = detail) });
      },
      error: () => (this.startingQueue = false),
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

  addStarboardIgnoredChannel(channelId: string): void {
    if (!channelId || !this.starboard || this.starboard.ignoredChannelIds.includes(channelId)) {
      this.starboardChannelToAdd = '';
      return;
    }
    this.onIgnoredChannelsChange([...this.starboard.ignoredChannelIds, channelId]);
    this.starboardChannelToAdd = '';
  }

  removeStarboardIgnoredChannel(channelId: string): void {
    if (!this.starboard) return;
    this.onIgnoredChannelsChange(this.starboard.ignoredChannelIds.filter(id => id !== channelId));
  }
}

function pad(n: number): string { return String(n).padStart(2, '0'); }
