import { Injectable, inject } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { environment } from '@env/environment';

export interface Conversation {
  id: string;
  peerId: string;
  name: string;
  photo: string | null;
  lastMessage: string | null;
  updatedAt: string;
  unread: number;
  blockedByMe: boolean;
  canSend: boolean;
  handle?: string | null;
  following?: boolean;
  incomingRequest?: boolean;
  outgoingRequest?: boolean;
  restrictedProfile?: boolean;
}
export interface ChatContact {
  id: string;
  name: string;
  photo: string | null;
  handle: string | null;
}
export interface CommunityRestriction {
  restricted: boolean;
  underReview: boolean;
  until: string | null;
}
export interface ChatAttachment {
  id: string;
  mimeType: string;
  extension: string;
  sizeBytes: number;
  widthPx: number | null;
  heightPx: number | null;
  scanStatus: string;
}
export type ChatMessageStatus = 'sending' | 'enviado' | 'entregado' | 'visto';
export interface ChatMessage {
  id: string;
  conversationId: string;
  authorId: string;
  text: string;
  createdAt: string;
  requestId: string;
  status?: ChatMessageStatus;
  deliveredAt?: string | null;
  seenAt?: string | null;
  canDeleteForEveryone?: boolean;
  deletedForEveryone?: boolean;
  attachments?: ChatAttachment[];
}
export interface ChatMessageInfo {
  id: string;
  status: ChatMessageStatus;
  sentAt: string;
  deliveredAt: string | null;
  seenAt: string | null;
  readReceiptsVisible: boolean;
  deletedForEveryone: boolean;
  attachmentCount: number;
}
export interface ChatPreferences {
  readReceiptsEnabled: boolean;
}
export interface MessagePage {
  items: ChatMessage[];
  hasMore: boolean;
}
@Injectable({ providedIn: 'root' })
export class ChatService {
  private readonly http = inject(HttpClient);
  private readonly base = `${environment.apiUrl}/chat`;
  list() {
    return this.http.get<Conversation[]>(`${this.base}/conversations`);
  }
  open(peerId: string) {
    return this.http.post<Conversation>(`${this.base}/conversations`, { peerId });
  }
  contacts(q = '') {
    return this.http.get<ChatContact[]>(`${this.base}/contacts`, { params: { q } });
  }
  accept(id: string) {
    return this.http.post<Conversation>(`${this.base}/conversations/${id}/accept`, {});
  }
  status() {
    return this.http.get<CommunityRestriction>(`${environment.apiUrl}/community/moderation/status`);
  }
  messages(id: string, before?: string, after?: string) {
    const params: Record<string, string> = {};
    if (before) params['before'] = before;
    if (after) params['after'] = after;
    return this.http.get<MessagePage>(`${this.base}/conversations/${id}/messages`, { params });
  }
  send(id: string, text: string, requestId: string, attachmentIds?: string[]) {
    const body: { text: string; requestId: string; attachmentIds?: string[] } = {
      text,
      requestId,
    };
    if (attachmentIds && attachmentIds.length > 0) {
      body.attachmentIds = attachmentIds;
    }
    return this.http.post<ChatMessage>(`${this.base}/conversations/${id}/messages`, body);
  }
  read(id: string, through: string) {
    return this.http.put<void>(`${this.base}/conversations/${id}/read`, { through });
  }
  deleteMessage(id: string, messageId: string, scope: 'everyone' | 'me') {
    return this.http.delete<{
      scope: 'everyone' | 'me';
      message?: ChatMessage;
      messageId?: string;
    }>(`${this.base}/conversations/${id}/messages/${messageId}`, { params: { scope } });
  }
  messageInfo(id: string, messageId: string) {
    return this.http.get<ChatMessageInfo>(
      `${this.base}/conversations/${id}/messages/${messageId}/info`,
    );
  }
  getPreferences() {
    return this.http.get<ChatPreferences>(`${this.base}/preferences`);
  }
  updatePreferences(readReceiptsEnabled: boolean) {
    return this.http.put<ChatPreferences>(`${this.base}/preferences`, { readReceiptsEnabled });
  }
  block(peerId: string, enabled: boolean) {
    const url = `${this.base}/users/${peerId}/block`;
    return enabled ? this.http.put<void>(url, {}) : this.http.delete<void>(url);
  }
  relationship(peerId: string) {
    return this.http.get<{ blockedByMe: boolean }>(`${this.base}/users/${peerId}/relationship`);
  }
  report(id: string, reason: string, category = 'otros', block = false) {
    return this.http.post<void>(`${this.base}/conversations/${id}/reports`, {
      reason,
      category,
      block,
    });
  }
}
