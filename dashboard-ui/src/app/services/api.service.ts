import { Injectable } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable } from 'rxjs';
import {
  MeResponse, BotStats, GuildListItem, GuildDetailResponse,
  ToggleMusicResponse, ToggleCommandResponse,
  GuildToggleResponse, GuildCommandToggleResponse,
  PauseResponse, MusicSearchResponse, QueueSongResponse, BanListResponse, WebhookResponse,
  LogCategoryInfo, LogCategoryToggleResponse,
  BroadcastResponse, GuildChannelInfo, GuildBroadcastResponse,
  StarboardConfig, StarboardSettingsUpdateRequest, GuildEmojiInfo,
  GuildVoiceChannelInfo, MusicSettings, MusicSettingsUpdateRequest,
  MusicVolumeResponse,
  MusicLoopResponse, MusicQueueAction,
  NicknameResponse, AutomodConfig, AutomodSettingsUpdateRequest,
} from '../models/models';

@Injectable({ providedIn: 'root' })
export class ApiService {
  constructor(private http: HttpClient) {}

  getMe(): Observable<MeResponse> {
    return this.http.get<MeResponse>('/api/me');
  }

  getStats(): Observable<BotStats> {
    return this.http.get<BotStats>('/api/stats');
  }

  getGuilds(): Observable<GuildListItem[]> {
    return this.http.get<GuildListItem[]>('/api/guilds');
  }

  getAdminGuilds(): Observable<GuildListItem[]> {
    return this.http.get<GuildListItem[]>('/api/admin/guilds');
  }

  getGuildDetail(id: string): Observable<GuildDetailResponse> {
    return this.http.get<GuildDetailResponse>(`/api/guilds/${id}`);
  }

  toggleGlobalMusic(): Observable<ToggleMusicResponse> {
    return this.http.post<ToggleMusicResponse>('/api/features/music/toggle', null);
  }

  toggleGlobalCommand(name: string): Observable<ToggleCommandResponse> {
    return this.http.post<ToggleCommandResponse>(`/api/features/command/${name}/toggle`, null);
  }

  toggleGuild(id: string): Observable<GuildToggleResponse> {
    return this.http.post<GuildToggleResponse>(`/api/guilds/${id}/toggle`, null);
  }

  stopGuildMusic(id: string): Observable<unknown> {
    return this.http.post(`/api/guilds/${id}/music/stop`, null);
  }

  toggleGuildCommand(guildId: string, name: string): Observable<GuildCommandToggleResponse> {
    return this.http.post<GuildCommandToggleResponse>(
      `/api/guilds/${guildId}/commands/${name}/toggle`, null
    );
  }

  getInviteUrl(): Observable<{ url: string }> {
    return this.http.get<{ url: string }>('/api/config/invite');
  }

  pauseGuildMusic(id: string): Observable<PauseResponse> {
    return this.http.post<PauseResponse>(`/api/guilds/${id}/music/pause`, null);
  }

  startGuildMusicQueue(id: string): Observable<unknown> {
    return this.http.post(`/api/guilds/${id}/music/start`, null);
  }

  skipGuildMusic(id: string): Observable<unknown> {
    return this.http.post(`/api/guilds/${id}/music/skip`, null);
  }

  removeQueueTrack(id: string, index: number): Observable<unknown> {
    return this.http.delete(`/api/guilds/${id}/music/queue/${index}`);
  }

  clearQueue(id: string): Observable<unknown> {
    return this.http.post(`/api/guilds/${id}/music/queue/clear`, null);
  }

  searchGuildMusic(id: string, query: string): Observable<MusicSearchResponse> {
    return this.http.get<MusicSearchResponse>(`/api/guilds/${id}/music/search`, { params: { q: query } });
  }

  queueSearchResult(id: string, query: string, index: number, action: MusicQueueAction): Observable<QueueSongResponse> {
    return this.http.post<QueueSongResponse>(`/api/guilds/${id}/music/queue`, { query, index, action });
  }

  queuePlaylist(id: string, query: string): Observable<QueueSongResponse> {
    return this.http.post<QueueSongResponse>(`/api/guilds/${id}/music/queue`, {
      query,
      index: 0,
      action: 'QUEUE_PLAYLIST',
    });
  }

  moveQueueTrack(id: string, index: number, direction: 'up' | 'down'): Observable<unknown> {
    return this.http.post(`/api/guilds/${id}/music/queue/${index}/move`, { direction });
  }

  getGuildVoiceChannels(id: string): Observable<GuildVoiceChannelInfo[]> {
    return this.http.get<GuildVoiceChannelInfo[]>(`/api/guilds/${id}/music/voice-channels`);
  }

  connectGuildMusic(id: string, channelId: string): Observable<unknown> {
    return this.http.post(`/api/guilds/${id}/music/connect`, { channelId });
  }

  getMusicSettings(id: string): Observable<MusicSettings> {
    return this.http.get<MusicSettings>(`/api/guilds/${id}/music/settings`);
  }

  updateMusicSettings(id: string, patch: MusicSettingsUpdateRequest): Observable<MusicSettings> {
    return this.http.put<MusicSettings>(`/api/guilds/${id}/music/settings`, patch);
  }

  updateMusicVolume(id: string, volume: number): Observable<MusicVolumeResponse> {
    return this.http.put<MusicVolumeResponse>(`/api/guilds/${id}/music/volume`, { volume });
  }

  toggleMusicLoop(id: string): Observable<MusicLoopResponse> {
    return this.http.post<MusicLoopResponse>(`/api/guilds/${id}/music/loop`, null);
  }

  getGlobalWebhook(): Observable<WebhookResponse> {
    return this.http.get<WebhookResponse>('/api/admin/webhook');
  }

  setGlobalWebhook(url: string | null): Observable<WebhookResponse> {
    return this.http.put<WebhookResponse>('/api/admin/webhook', { url });
  }

  getLogSettings(): Observable<LogCategoryInfo[]> {
    return this.http.get<LogCategoryInfo[]>('/api/admin/logs/settings');
  }

  toggleLogCategory(name: string): Observable<LogCategoryToggleResponse> {
    return this.http.post<LogCategoryToggleResponse>(`/api/admin/logs/${name}/toggle`, null);
  }

  getBans(): Observable<BanListResponse> {
    return this.http.get<BanListResponse>('/api/admin/bans');
  }

  banUser(userId: string): Observable<BanListResponse> {
    return this.http.put<BanListResponse>(`/api/admin/bans/${userId}`, null);
  }

  unbanUser(userId: string): Observable<BanListResponse> {
    return this.http.delete<BanListResponse>(`/api/admin/bans/${userId}`);
  }

  broadcastToAll(message: string): Observable<BroadcastResponse> {
    return this.http.post<BroadcastResponse>('/api/admin/broadcast', { message });
  }

  getGuildChannels(guildId: string): Observable<GuildChannelInfo[]> {
    return this.http.get<GuildChannelInfo[]>(`/api/admin/guilds/${guildId}/channels`);
  }

  broadcastToGuildChannel(guildId: string, channelId: string, message: string): Observable<GuildBroadcastResponse> {
    return this.http.post<GuildBroadcastResponse>(`/api/admin/guilds/${guildId}/broadcast`, { channelId, message });
  }

  getStarboard(guildId: string): Observable<StarboardConfig> {
    return this.http.get<StarboardConfig>(`/api/guilds/${guildId}/starboard`);
  }

  createStarboard(guildId: string, name: string): Observable<StarboardConfig> {
    return this.http.post<StarboardConfig>(`/api/guilds/${guildId}/starboard`, { name });
  }

  updateStarboardSettings(guildId: string, patch: StarboardSettingsUpdateRequest): Observable<StarboardConfig> {
    return this.http.put<StarboardConfig>(`/api/guilds/${guildId}/starboard/settings`, patch);
  }

  getGuildChannelList(guildId: string): Observable<GuildChannelInfo[]> {
    return this.http.get<GuildChannelInfo[]>(`/api/guilds/${guildId}/channels`);
  }

  getGuildEmojis(guildId: string): Observable<GuildEmojiInfo[]> {
    return this.http.get<GuildEmojiInfo[]>(`/api/guilds/${guildId}/emojis`);
  }

  getGuildNickname(guildId: string): Observable<NicknameResponse> {
    return this.http.get<NicknameResponse>(`/api/guilds/${guildId}/nickname`);
  }

  updateGuildNickname(guildId: string, nickname: string | null): Observable<NicknameResponse> {
    return this.http.put<NicknameResponse>(`/api/guilds/${guildId}/nickname`, { nickname });
  }

  getAutomod(guildId: string): Observable<AutomodConfig> {
    return this.http.get<AutomodConfig>(`/api/guilds/${guildId}/automod`);
  }

  updateAutomodSettings(guildId: string, patch: AutomodSettingsUpdateRequest): Observable<AutomodConfig> {
    return this.http.put<AutomodConfig>(`/api/guilds/${guildId}/automod/settings`, patch);
  }

  updateAutomodBannedWords(guildId: string, words: string[]): Observable<AutomodConfig> {
    return this.http.put<AutomodConfig>(`/api/guilds/${guildId}/automod/banned-words`, { words });
  }

  updateAutomodIgnoredChannels(guildId: string, channelIds: string[]): Observable<AutomodConfig> {
    return this.http.put<AutomodConfig>(`/api/guilds/${guildId}/automod/ignored-channels`, { channelIds });
  }

  updateAutomodIgnoredUsers(guildId: string, userIds: string[]): Observable<AutomodConfig> {
    return this.http.put<AutomodConfig>(`/api/guilds/${guildId}/automod/ignored-users`, { userIds });
  }
}
