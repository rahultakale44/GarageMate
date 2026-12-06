/**
 * useStompClient — shared STOMP connection hook.
 *
 * Replaces the per-component `io()` Socket.IO connections with a single
 * managed STOMP client over SockJS at /ws.
 *
 * Usage:
 *   const { subscribe, connected } = useStompClient();
 *   useEffect(() => {
 *     if (!connected) return;
 *     const sub = subscribe('/user/queue/events', (envelope) => { ... });
 *     return () => sub?.unsubscribe();
 *   }, [connected]);
 *
 * Reconnection:
 *   The Client auto-reconnects after `reconnectDelay` ms.  When it does,
 *   `onConnect` fires and `connected` flips false → true, which causes each
 *   consuming useEffect to re-run: the cleanup unsubscribes the dead
 *   subscription and the body re-subscribes on the new session.
 *
 * Event envelope from the Java backend:
 *   { event: string, data: Record<string, unknown>, timestamp: string }
 */
import { useCallback, useEffect, useRef, useState } from 'react';
import { Client, type IMessage, type StompSubscription } from '@stomp/stompjs';
import SockJS from 'sockjs-client';
import { SOCKET_URL } from '@/config/api';

export interface StompEnvelope {
  event: string;
  data: Record<string, unknown>;
  timestamp: string;
}

export interface UseStompClientResult {
  /** True once the CONNECT handshake completes (and after every reconnect). */
  connected: boolean;
  /**
   * Subscribe to a destination.
   * Returns the subscription so the caller can unsubscribe on cleanup.
   * Returns null when not yet connected or the client is unavailable.
   * The function reference is stable (useCallback) — safe to list as a dep.
   */
  subscribe: (
    destination: string,
    callback: (envelope: StompEnvelope) => void
  ) => StompSubscription | null;
}

const useStompClient = (): UseStompClientResult => {
  const clientRef = useRef<Client | null>(null);
  const [connected, setConnected] = useState(false);

  useEffect(() => {
    const token = localStorage.getItem('accessToken');
    if (!token) return;

    const client = new Client({
      webSocketFactory: () => new SockJS(`${SOCKET_URL}/ws`),
      connectHeaders: {
        Authorization: `Bearer ${token}`,
      },
      reconnectDelay: 5000,
      onConnect: () => {
        setConnected(true);
      },
      onDisconnect: () => {
        setConnected(false);
      },
      onStompError: (frame) => {
        // Log without exposing token or sensitive headers
        console.warn('[STOMP] broker error:', frame.headers?.message ?? 'unknown');
        setConnected(false);
      },
    });

    client.activate();
    clientRef.current = client;

    return () => {
      // Intentional deactivation on unmount — sets clientRef to null before
      // deactivate() so subscribe() cannot be called on a dead client.
      clientRef.current = null;
      client.deactivate();
      setConnected(false);
    };
  }, []);

  /**
   * Stable subscribe function (useCallback with no deps — clientRef is a ref,
   * not state, so it never changes identity).
   */
  const subscribe = useCallback(
    (
      destination: string,
      callback: (envelope: StompEnvelope) => void
    ): StompSubscription | null => {
      const client = clientRef.current;
      if (!client?.connected) return null;

      return client.subscribe(destination, (message: IMessage) => {
        try {
          const envelope: StompEnvelope = JSON.parse(message.body);
          callback(envelope);
        } catch {
          // Malformed frame — ignore silently
        }
      });
    },
    [] // clientRef.current is accessed via the ref, not captured as a closure value
  );

  return { connected, subscribe };
};

export default useStompClient;
