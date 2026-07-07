import { Injectable } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable } from 'rxjs';
import {
  MeResponse, BotStats, GuildListItem, GuildDetailResponse,
  ToggleMusicResponse, ToggleCommandResponse,
  GuildToggleResponse, GuildCommandToggleResponse,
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
}
