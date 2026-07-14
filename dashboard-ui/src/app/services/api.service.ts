import { Injectable } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable } from 'rxjs';
import {
  MeResponse, BotStats, GuildListItem, GuildDetailResponse,
  ToggleMusicResponse, ToggleCommandResponse,
  GuildToggleResponse, GuildCommandToggleResponse,
  PauseResponse, BanListResponse, WebhookResponse,
  LogCategoryInfo, LogCategoryToggleResponse,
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

  skipGuildMusic(id: string): Observable<unknown> {
    return this.http.post(`/api/guilds/${id}/music/skip`, null);
  }

  removeQueueTrack(id: string, index: number): Observable<unknown> {
    return this.http.delete(`/api/guilds/${id}/music/queue/${index}`);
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
}
