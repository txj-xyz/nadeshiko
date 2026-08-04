import { Routes } from '@angular/router';
import { authGuard } from './guards/auth.guard';
import { adminGuard } from './guards/admin.guard';
import { LandingComponent } from './pages/landing/landing.component';
import { DashboardLayoutComponent } from './pages/dashboard/dashboard-layout.component';
import { DashboardHomeComponent } from './pages/dashboard/dashboard-home.component';
import { DashboardMusicComponent } from './pages/dashboard/dashboard-music.component';
import { GlobalViewComponent } from './components/global-view/global-view.component';
import { GuildViewComponent } from './components/guild-view/guild-view.component';

export const routes: Routes = [
  { path: '', component: LandingComponent, pathMatch: 'full' },
  {
    path: 'dashboard',
    component: DashboardLayoutComponent,
    canActivate: [authGuard],
    children: [
      { path: '', component: DashboardHomeComponent, pathMatch: 'full' },
      { path: 'music', component: DashboardMusicComponent },
      { path: 'guild/:id', component: GuildViewComponent },
      { path: 'guild/:id/:section', component: GuildViewComponent },
    ],
  },
  {
    path: 'admin',
    component: DashboardLayoutComponent,
    canActivate: [authGuard, adminGuard],
    children: [
      { path: '', component: GlobalViewComponent, pathMatch: 'full' },
      { path: 'guild/:id', component: GuildViewComponent },
    ],
  },
  { path: '**', redirectTo: '' },
];
