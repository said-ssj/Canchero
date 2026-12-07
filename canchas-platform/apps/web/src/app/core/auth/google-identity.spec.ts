import { afterEach, describe, expect, it, vi } from 'vitest';

describe('Google Identity page lifecycle', () => {
  afterEach(() => {
    delete (window as any).google;
    vi.resetModules();
  });

  it('initializes once across login visits and dispatches only to the current mounted receiver', async () => {
    const initialize = vi.fn();
    const gis = { initialize, renderButton: vi.fn() };
    (window as any).google = { accounts: { id: gis } };
    const { connectGoogleIdentity } = await import('./google-identity');
    const first = vi.fn(),
      second = vi.fn();
    const a = await connectGoogleIdentity('client', first);
    const b = await connectGoogleIdentity('client', second);
    expect(initialize).toHaveBeenCalledTimes(1);
    a.dispose();
    initialize.mock.calls[0][0].callback({ credential: 'provider-token' });
    expect(first).not.toHaveBeenCalled();
    expect(second).toHaveBeenCalledWith('provider-token', expect.stringMatching(/^[a-f0-9]{64}$/));
    b.dispose();
    initialize.mock.calls[0][0].callback({ credential: 'late-token' });
    expect(second).toHaveBeenCalledTimes(1);
    await expect(connectGoogleIdentity('another-client', vi.fn())).rejects.toThrow('otro cliente');
  });
});
