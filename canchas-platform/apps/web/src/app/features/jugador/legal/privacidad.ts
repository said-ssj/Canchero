import { Component } from '@angular/core';
import { RouterLink } from '@angular/router';
import { MatButtonModule } from '@angular/material/button';
import { MatIconModule } from '@angular/material/icon';

@Component({
  selector: 'app-privacidad',
  imports: [RouterLink, MatButtonModule, MatIconModule],
  styleUrl: './legal.css',
  templateUrl: './privacidad.html',
})
export class PrivacyPage {}
export { PrivacyPage as Privacidad };
