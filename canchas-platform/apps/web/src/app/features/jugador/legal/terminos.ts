import { Component } from '@angular/core';
import { RouterLink } from '@angular/router';
import { MatButtonModule } from '@angular/material/button';
import { MatIconModule } from '@angular/material/icon';

@Component({
  selector: 'app-terminos',
  imports: [RouterLink, MatButtonModule, MatIconModule],
  styleUrl: './legal.css',
  templateUrl: './terminos.html',
})
export class TermsPage {}
export { TermsPage as Terminos };
