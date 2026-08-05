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
  volume: number;
  looping: boolean;
}

export interface CommandInfo {
  name: string;
  description: string;
  enabled: boolean;
  isMusic: boolean;
  isFun: boolean;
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
  isFun: boolean;
}

export interface GuildLogEntry {
  commandName: string;
  userId: string;
  userName: string;
  timestamp: number;
  success: boolean;
  source: 'DISCORD' | 'WEB';
  detail: string | null;
}

export interface ToggleMusicResponse { musicEnabled: boolean; }
export interface ToggleCommandResponse { name: string; enabled: boolean; }
export interface GuildToggleResponse { id: string; enabled: boolean; }
export interface GuildCommandToggleResponse { name: string; guildEnabled: boolean; }
export interface PauseResponse { isPaused: boolean; }
export interface MusicPlaylistInfo { name: string; trackCount: number; }
export interface MusicSearchResponse { results: QueueTrack[]; playlist: MusicPlaylistInfo | null; }
export interface QueueSongResponse { playing: boolean; track: QueueTrack; queuedCount: number; }
export type MusicQueueAction = 'QUEUE' | 'PLAY_NOW' | 'QUEUE_PLAYLIST';
export interface GuildVoiceChannelInfo { id: string; name: string; userCount: number; }
export interface MoveQueueTrackRequest { direction: 'up' | 'down'; }
export interface MusicSettings {
  autoDisconnectMinutes: number;
  alwaysOn: boolean;
  defaultVolume: number;
  maxQueueSize: number;
  allowPlaylists: boolean;
}
export interface MusicSettingsUpdateRequest {
  autoDisconnectMinutes?: number;
  alwaysOn?: boolean;
  defaultVolume?: number;
  maxQueueSize?: number;
  allowPlaylists?: boolean;
}
export interface MusicVolumeResponse { volume: number; }
export interface MusicLoopResponse { looping: boolean; }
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

export interface NicknameResponse { nickname: string | null; }

export type AutomodAction = 'WARN' | 'DELETE' | 'TIMEOUT';
export interface AutomodConfig {
  enabled: boolean;
  linkFilterEnabled: boolean;
  mentionSpamThreshold: number;
  capsSpamThreshold: number;
  action: AutomodAction;
  timeoutSeconds: number;
  bannedWords: string[];
  ignoredChannelIds: string[];
  ignoredUserIds: string[];
}
export interface AutomodSettingsUpdateRequest {
  enabled?: boolean;
  linkFilterEnabled?: boolean;
  mentionSpamThreshold?: number;
  capsSpamThreshold?: number;
  action?: AutomodAction;
  timeoutSeconds?: number;
}
