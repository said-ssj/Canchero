import { Component } from '@angular/core';
import { MatIconModule } from '@angular/material/icon';
import { RouterLink } from '@angular/router';
import { environment } from '@env/environment';

@Component({
  selector: 'app-terminos',
  imports: [RouterLink, MatIconModule],
  styleUrl: './legal.css',
  templateUrl: './terminos.html',
})
export class TermsPage {
  protected readonly business = environment.business;
}

export { TermsPage as Terminos };
