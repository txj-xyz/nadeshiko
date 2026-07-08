import { Component, inject, OnInit } from '@angular/core';
import { RouterOutlet, RouterLink, RouterLinkActive } from '@angular/router';
import { AsyncPipe } from '@angular/common';
import { map } from 'rxjs';
import { MatSidenavModule } from '@angular/material/sidenav';
import { MatToolbarModule } from '@angular/material/toolbar';
import { MatListModule } from '@angular/material/list';
import { MatButtonModule } from '@angular/material/button';
import { MatDividerModule } from '@angular/material/divider';
import { MatTooltipModule } from '@angular/material/tooltip';
import { AuthService } from '../../services/auth.service';
import { StatsService } from '../../services/stats.service';
import { GuildService } from '../../services/guild.service';
import { GuildListItem, MeResponse } from '../../models/models';

@Component({
  selector: 'app-dashboard-layout',
  standalone: true,
  imports: [
    RouterOutlet, RouterLink, RouterLinkActive, AsyncPipe,
    MatSidenavModule, MatToolbarModule, MatListModule,
    MatButtonModule, MatDividerModule, MatTooltipModule,
  ],
  templateUrl: './dashboard-layout.component.html',
  styleUrl: './dashboard-layout.component.scss',
})
export class DashboardLayoutComponent implements OnInit {
  private auth = inject(AuthService);
  private guilds = inject(GuildService);
  readonly stats = inject(StatsService);

  user$ = this.auth.user$;
  isAdmin$ = this.auth.user$.pipe(map(u => u?.isAdmin ?? false));
  connected$ = this.stats.connected$;
  botGuilds$ = this.guilds.guilds$.pipe(map(g => g.filter(x => x.botPresent)));
  inviteGuilds$ = this.guilds.guilds$.pipe(map(g => g.filter(x => !x.botPresent)));

  ngOnInit(): void {
    this.stats.connect();
    this.guilds.reload();
  }

  avatarUrl(user: MeResponse): string {
    return this.auth.avatarUrl(user);
  }

  trackById(_: number, item: GuildListItem): string {
    return item.id;
  }
}
