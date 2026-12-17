export interface TimelineItem {
  date: string;
  entryId: string;
  kind: string;
  title: string;
  preview: string;
  tags: string[];
  markdownPath: string;
}

export interface TopicSummary {
  name: string;
  category: string;
  mentionCount: number;
  entryIds: string[];
}

export interface OpenThread {
  entryId: string;
  entryTitle: string;
  kind: string;
  text: string;
  markdownPath: string;
  createdAt: string;
}

export interface BrainDashboard {
  workspaceRoot: string;
  totalEntries: number;
  inboxCount: number;
  linkCount: number;
  openThreadCount: number;
  countsByKind: Record<string, number>;
  recentEntries: TimelineItem[];
  topTopics: TopicSummary[];
  enabledIntegrations: string[];
}

export interface NotebookSummary {
  id: string;
  displayName: string;
  description: string;
  entryCount: number;
}

export interface ModelPreset {
  id: string;
  slot: string;
  modelId: string;
  runtime: string;
  enabledByDefault: boolean;
  flexibleSlot: boolean;
  dimensions: number | null;
  footprint: string;
  notes: string;
}

export interface ModelSlotStatus {
  slot: string;
  selected: string;
  state: string;
}

export interface ModelsStatusSnapshot {
  slots: ModelSlotStatus[];
  installHint: string;
}

export interface SearchCitation {
  entryId: string;
  title: string;
  kind: string;
  trustLevel: string;
  superseded: boolean;
  markdownPath: string;
  timestampLabel: string;
  excerpt: string;
}

export interface BrainSearchAnswer {
  question: string;
  status: string;
  summary: string;
  citations: SearchCitation[];
  graphPaths?: string[];
  trustNotice?: string | null;
}

export interface SpinProfileSnapshot {
  schemaVersion: string;
  profileId: string;
  defaultCapturePreset: string;
  graphStyle: string;
  activeVisionOcrModel: string;
  activeEmbeddingPreset: string;
  modelPresets: ModelPreset[];
}

export interface KronicleClientOptions {
  baseUrl?: string;
  runtimeId?: string;
  fetchImpl?: typeof fetch;
}

export class KronicleBrainClient {
  private readonly baseUrl: string;
  private readonly runtimeId?: string;
  private readonly fetchImpl: typeof fetch;

  constructor(options: KronicleClientOptions = {}) {
    this.baseUrl = (options.baseUrl ?? '').replace(/\/$/, '');
    this.runtimeId = options.runtimeId;
    this.fetchImpl = options.fetchImpl ?? globalThis.fetch.bind(globalThis);
  }

  private async request<T>(path: string, init?: RequestInit): Promise<T> {
    const headers: Record<string, string> = {
      'Content-Type': 'application/json',
      ...(init?.headers as Record<string, string> | undefined)
    };
    if (this.runtimeId) {
      headers['X-Kronicle-Runtime-Id'] = this.runtimeId;
    }
    const resp = await this.fetchImpl(`${this.baseUrl}${path}`, { ...init, headers });
    if (!resp.ok) {
      const text = await resp.text();
      throw new Error(`Kronicle API ${resp.status}: ${text}`);
    }
    return (await resp.json()) as T;
  }

  getDashboard(): Promise<BrainDashboard> {
    return this.request<BrainDashboard>('/api/kronicle/dashboard');
  }

  captureNote(payload: { title?: string; content: string; kind?: string; tags?: string[] }): Promise<unknown> {
    return this.request('/api/kronicle/entries/capture', {
      method: 'POST',
      body: JSON.stringify(payload)
    });
  }

  appendDailyLog(bullet: string, tags?: string[]): Promise<unknown> {
    return this.request('/api/kronicle/daily', {
      method: 'POST',
      body: JSON.stringify({ bullet, tags: tags ?? [] })
    });
  }

  listOpenThreads(): Promise<{ openThreads: OpenThread[] }> {
    return this.request<{ openThreads: OpenThread[] }>('/api/kronicle/threads');
  }

  gardenInbox(apply: boolean): Promise<unknown> {
    return this.request('/api/kronicle/garden', {
      method: 'POST',
      body: JSON.stringify({ apply })
    });
  }

  listNotebooks(): Promise<{ notebooks: NotebookSummary[] }> {
    return this.request<{ notebooks: NotebookSummary[] }>('/api/kronicle/notebooks');
  }

  loadNotebook(notebookId: string): Promise<unknown> {
    return this.request(`/api/kronicle/notebooks/${encodeURIComponent(notebookId)}/load`, { method: 'POST' });
  }

  getProfile(): Promise<SpinProfileSnapshot> {
    return this.request<SpinProfileSnapshot>('/api/kronicle/profile');
  }

  getModelsStatus(): Promise<ModelsStatusSnapshot> {
    return this.request<ModelsStatusSnapshot>('/api/kronicle/models/status');
  }

  searchBrain(query: string, limit = 6): Promise<BrainSearchAnswer> {
    return this.request<BrainSearchAnswer>(`/api/kronicle/search?q=${encodeURIComponent(query)}&limit=${limit}`);
  }

  clipUrl(urlOrSource: string, commentary?: string): Promise<unknown> {
    return this.request('/api/kronicle/clip', {
      method: 'POST',
      body: JSON.stringify({ urlOrSource, commentary })
    });
  }

  syncBrain(vaultDir?: string): Promise<unknown> {
    return this.request('/api/kronicle/sync', {
      method: 'POST',
      body: JSON.stringify(vaultDir ? { vaultDir } : {})
    });
  }

  selectModelSlot(slot: string, modelId: string): Promise<SpinProfileSnapshot> {
    return this.request<SpinProfileSnapshot>('/api/kronicle/models/select', {
      method: 'POST',
      body: JSON.stringify({ slot, modelId })
    });
  }
}
