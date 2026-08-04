export interface MeResponse {
  discordId: string;
  username: string;
  avatar: string | null;
  isAdmin: boolean;
}

export interface GuildListItem {
  id: string;
  name: string;
  icon: string | null;
  botPresent: boolean;
  enabled: boolean;
  canManage: boolean;
  inviteUrl: string | null;
  hasMusic: boolean;
}

export interface BotStats {
  uptimeSeconds: number;
  guildCount: number;
  activeMusicSessions: number;
  musicModuleEnabled: boolean;
  musicSessions: GuildMusicSessionInfo[];
  commands: CommandInfo[];
}

export interface GuildMusicSessionInfo {
  guildId: string;
  currentTrack: string | null;
  currentTrackArtwork: string | null;
  durationMs: number;
  positionMs: number;
  queueSize: number;
  isPaused: boolean;
}

export interface CommandInfo {
  name: string;
  description: string;
  enabled: boolean;
  isMusic: boolean;
}

export interface GuildDetailResponse {
  id: string;
  name: string;
  icon: string | null;
  enabled: boolean;
  musicSession: GuildMusicSessionInfo | null;
  queue: QueueTrack[];
  commands: GuildCommandState[];
  logs: GuildLogEntry[];
}

export interface QueueTrack {
  title: string;
  author: string | null;
  durationMs: number;
  artworkUrl: string | null;
}

export interface GuildCommandState {
  name: string;
  description: string;
  globallyEnabled: boolean;
  guildEnabled: boolean;
  isMusic: boolean;
}

export interface GuildLogEntry {
  commandName: string;
  userId: string;
  userName: string;
  timestamp: number;
  success: boolean;
}

export interface ToggleMusicResponse { musicEnabled: boolean; }
export interface ToggleCommandResponse { name: string; enabled: boolean; }
export interface GuildToggleResponse { id: string; enabled: boolean; }
export interface GuildCommandToggleResponse { name: string; guildEnabled: boolean; }
export interface PauseResponse { isPaused: boolean; }
export interface MusicSearchResponse { results: QueueTrack[]; }
export interface QueueSongResponse { playing: boolean; track: QueueTrack; }
export interface GuildVoiceChannelInfo { id: string; name: string; userCount: number; }
export interface MoveQueueTrackRequest { direction: 'up' | 'down'; }
export interface BanListResponse { bannedUserIds: string[]; }
export interface WebhookResponse { url: string | null; }

export interface LogCategoryInfo {
  name: string;
  displayName: string;
  description: string;
  enabled: boolean;
}
export interface LogCategoryToggleResponse { name: string; enabled: boolean; }

export interface BroadcastResult {
  guildId: string;
  guildName: string;
  success: boolean;
  error: string | null;
}
export interface BroadcastResponse { results: BroadcastResult[]; }
export interface GuildChannelInfo { id: string; name: string; }
export interface GuildBroadcastResponse { ok: boolean; error: string | null; }

export interface StarboardConfig {
  channelId: string | null;
  channelName: string | null;
  starLimit: number;
  allowNsfw: boolean;
  showJumpLink: boolean;
  allowSelfStar: boolean;
  locked: boolean;
  autoStar: boolean;
  emojiUnicode: string | null;
  emojiCustomId: string | null;
  emojiCustomName: string | null;
  emojiCustomAnimated: boolean;
  ignoredChannelIds: string[];
}
export interface StarboardCreateRequest { name: string; }
export interface StarboardSettingsUpdateRequest {
  starLimit?: number;
  allowNsfw?: boolean;
  showJumpLink?: boolean;
  allowSelfStar?: boolean;
  locked?: boolean;
  autoStar?: boolean;
  emojiUnicode?: string;
  emojiCustomId?: string;
  emojiCustomName?: string;
  emojiCustomAnimated?: boolean;
  ignoredChannelIds?: string[];
}
export interface GuildEmojiInfo { id: string; name: string; animated: boolean; url: string; }
