import { HttpErrorResponse, HttpInterceptorFn } from '@angular/common/http';
import { inject } from '@angular/core';
import { catchError, throwError } from 'rxjs';
import { API_BASE_URL } from '../config/api.config';
import { SessionService } from '../services/session.service';

const PUBLIC_ENDPOINTS = [
  { method: 'POST', path: '/api/auth/login' },
  { method: 'POST', path: '/api/usuarios' },
];

export const authInterceptor: HttpInterceptorFn = (req, next) => {
  const session = inject(SessionService);
  const apiBaseUrl = inject(API_BASE_URL);

  const url = new URL(req.url, apiBaseUrl);
  const isApiRequest = url.origin === new URL(apiBaseUrl).origin;
  const path = url.pathname.replace(/\/+$/, '');
  const isPublic = PUBLIC_ENDPOINTS.some((e) => e.method === req.method && e.path === path);

  const token = isApiRequest && !isPublic ? session.getToken() : null;
  const authReq = token ? req.clone({ setHeaders: { Authorization: `Bearer ${token}` } }) : req;

  return next(authReq).pipe(
    catchError((error: unknown) => {
      if (error instanceof HttpErrorResponse && error.status === 401) {
        session.clear();
      }
      return throwError(() => error);
    }),
  );
};
