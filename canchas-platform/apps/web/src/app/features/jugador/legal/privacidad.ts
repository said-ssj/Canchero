import { Component } from '@angular/core';
import { MatIconModule } from '@angular/material/icon';
import { RouterLink } from '@angular/router';
import { environment } from '@env/environment';

@Component({
  selector: 'app-privacidad',
  imports: [RouterLink, MatIconModule],
  styleUrl: './legal.css',
  templateUrl: './privacidad.html',
})
export class PrivacyPage {
  protected readonly business = environment.business;
}

export { PrivacyPage as Privacidad };
