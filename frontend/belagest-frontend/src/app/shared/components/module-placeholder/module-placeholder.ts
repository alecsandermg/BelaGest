import { Component, inject } from '@angular/core';
import { ActivatedRoute } from '@angular/router';

/** Temporary page for modules that are not implemented yet. The title comes from the route. */
@Component({
  selector: 'app-module-placeholder',
  templateUrl: './module-placeholder.html',
  styleUrl: './module-placeholder.scss',
})
export class ModulePlaceholder {
  protected readonly title = inject(ActivatedRoute).snapshot.title ?? '';
}
