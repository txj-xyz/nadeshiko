import {Component, inject, Inject, OnInit} from '@angular/core';
import { RouterOutlet, RouterLink, RouterLinkActive } from '@angular/router';
import { AsyncPipe } from '@angular/common';
import { map } from 'rxjs';
import { MatSidenavModule } from '@angular/material/sidenav';
import { MatToolbarModule } from '@angular/material/toolbar';
import { MatListModule } from '@angular/material/list';
import { MatIconModule } from '@angular/material/icon';
import { MatButtonModule } from '@angular/material/button';
import { MatDividerModule } from '@angular/material/divider';
import { MatTooltipModule } from '@angular/material/tooltip';
import { AuthService } from './services/auth.service';
import { StatsService } from './services/stats.service';
import { GuildService } from './services/guild.service';
import { GuildListItem, MeResponse } from './models/models';

@Component({
  selector: 'app-root',
  standalone: true,
  imports: [
    RouterOutlet, RouterLink, RouterLinkActive, AsyncPipe,
    MatSidenavModule, MatToolbarModule, MatListModule,
    MatIconModule, MatButtonModule, MatDividerModule, MatTooltipModule,
  ],
  templateUrl: './app.component.html',
  styleUrl: './app.component.scss',
})
export class AppComponent implements OnInit {
  private auth = inject(AuthService);
  private guilds = inject(GuildService);
  readonly stats = inject(StatsService)

  user$ = this.auth.user$;
  connected$ = this.stats.connected$;
  botGuilds$ = this.guilds.guilds$.pipe(map(g => g.filter(x => x.botPresent)));
  inviteGuilds$ = this.guilds.guilds$.pipe(map(g => g.filter(x => !x.botPresent)));


  ngOnInit(): void {
    this.auth.loadUser();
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
