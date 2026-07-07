import { inject } from '@angular/core';
import { CanActivateFn } from '@angular/router';
import { HttpClient } from '@angular/common/http';
import { map, catchError, of } from 'rxjs';

export const authGuard: CanActivateFn = () => {
  const http = inject(HttpClient);
  return http.get('/api/me').pipe(
    map(() => true),
    catchError(() => {
      window.location.href = '/auth/discord';
      return of(false);
    })
  );
};
