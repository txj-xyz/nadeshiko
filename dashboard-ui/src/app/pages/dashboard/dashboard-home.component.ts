import { Component, inject } from '@angular/core';
import { AsyncPipe } from '@angular/common';
import { RouterLink } from '@angular/router';
import { map } from 'rxjs';
import { MatCardModule } from '@angular/material/card';
import { MatButtonModule } from '@angular/material/button';
import { MatChipsModule } from '@angular/material/chips';
import { AuthService } from '../../services/auth.service';
import { GuildService } from '../../services/guild.service';

@Component({
  selector: 'app-dashboard-home',
  standalone: true,
  imports: [AsyncPipe, RouterLink, MatCardModule, MatButtonModule, MatChipsModule],
  templateUrl: './dashboard-home.component.html',
  styleUrl: './dashboard-home.component.scss',
})
export class DashboardHomeComponent {
  private auth = inject(AuthService);
  private guilds = inject(GuildService);

  user$ = this.auth.user$;
  botGuilds$ = this.guilds.guilds$.pipe(map(g => g.filter(x => x.botPresent)));
  inviteGuilds$ = this.guilds.guilds$.pipe(map(g => g.filter(x => !x.botPresent)));
}
