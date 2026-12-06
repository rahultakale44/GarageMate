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
 * Event envelope from the Java backend:
 *   { event: string, data: Record<string, unknown>, timestamp: string }
 */
import { useEffect, useRef, useState } from 'react';
import { Client, type IMessage, type StompSubscription } from '@stomp/stompjs';
import SockJS from 'sockjs-client';
import { SOCKET_URL } from '@/config/api';

export interface StompEnvelope {
  event: string;
  data: Record<string, unknown>;
  timestamp: string;
}

export interface UseStompClientResult {
  /** True once the CONNECT handshake completes. */
  connected: boolean;
  /**
   * Subscribe to a destination.
   * Returns the subscription object so the caller can unsubscribe on unmount.
   * Returns null when not yet connected.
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
        console.warn('[STOMP] error:', frame.headers?.message);
        setConnected(false);
      },
    });

    client.activate();
    clientRef.current = client;

    return () => {
      client.deactivate();
      clientRef.current = null;
      setConnected(false);
    };
  }, []);

  const subscribe = (
    destination: string,
    callback: (envelope: StompEnvelope) => void
  ): StompSubscription | null => {
    const client = clientRef.current;
    if (!client || !client.connected) return null;

    return client.subscribe(destination, (message: IMessage) => {
      try {
        const envelope: StompEnvelope = JSON.parse(message.body);
        callback(envelope);
      } catch {
        // Malformed message — ignore silently
      }
    });
  };

  return { connected, subscribe };
};

export default useStompClient;
