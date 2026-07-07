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
  commands: GuildCommandState[];
  logs: GuildLogEntry[];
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
