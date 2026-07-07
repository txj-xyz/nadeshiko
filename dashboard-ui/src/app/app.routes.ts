import { Routes } from '@angular/router';
import { authGuard } from './guards/auth.guard';
import { GlobalViewComponent } from './components/global-view/global-view.component';
import { GuildViewComponent } from './components/guild-view/guild-view.component';

export const routes: Routes = [
  { path: '', redirectTo: 'global', pathMatch: 'full' },
  { path: 'global',    component: GlobalViewComponent, canActivate: [authGuard] },
  { path: 'guild/:id', component: GuildViewComponent,  canActivate: [authGuard] },
  { path: '**', redirectTo: 'global' },
];
