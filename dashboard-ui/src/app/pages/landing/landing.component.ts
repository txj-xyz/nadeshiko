import { Component, inject, OnInit } from '@angular/core';
import { AsyncPipe } from '@angular/common';
import { RouterLink } from '@angular/router';
import { MatButtonModule } from '@angular/material/button';
import { catchError, map, of } from 'rxjs';
import { AuthService } from '../../services/auth.service';
import { ApiService } from '../../services/api.service';

@Component({
  selector: 'app-landing',
  standalone: true,
  imports: [AsyncPipe, RouterLink, MatButtonModule],
  templateUrl: './landing.component.html',
  styleUrl: './landing.component.scss',
})
export class LandingComponent implements OnInit {
  private auth = inject(AuthService);
  private api = inject(ApiService);

  user$ = this.auth.user$;
  inviteUrl$ = this.api.getInviteUrl().pipe(
    map(r => r.url),
    catchError(() => of(null)),
  );

  ngOnInit(): void {
    this.auth.loadUser();
  }
}
