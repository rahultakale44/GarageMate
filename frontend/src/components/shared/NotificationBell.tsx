/**
 * Real-time notification bell using STOMP/WebSocket.
 * Subscribes to /user/queue/events for per-user events and increments the
 * unread badge on request:new, payment:success, and request:status-changed.
 */
import { useEffect, useState } from 'react';
import { Bell } from 'lucide-react';
import { useAuth } from '@/context/AuthContext';
import useStompClient from '@/hooks/useStompClient';

interface NotificationBellProps {
  onClick?: () => void;
}

const NotificationBell: React.FC<NotificationBellProps> = ({ onClick }) => {
  const { user } = useAuth();
  const [unread, setUnread] = useState(0);
  const { connected, subscribe } = useStompClient();

  useEffect(() => {
    if (!user || !connected) return;

    const sub = subscribe('/user/queue/events', (envelope) => {
      const { event } = envelope;
      if (
        event === 'request:new' ||
        event === 'payment:success' ||
        event === 'request:status-changed' ||
        event === 'notification'
      ) {
        setUnread((n) => n + 1);
      }
    });

    return () => { sub?.unsubscribe(); };
  }, [user?._id, connected]);

  return (
    <button
      onClick={() => { setUnread(0); onClick?.(); }}
      className="relative p-2 rounded-lg transition-colors"
      style={{ color: '#94a3b8' }}
      onMouseEnter={e => { (e.currentTarget as HTMLElement).style.background = 'rgba(255,255,255,0.08)'; (e.currentTarget as HTMLElement).style.color = '#fff'; }}
      onMouseLeave={e => { (e.currentTarget as HTMLElement).style.background = 'transparent'; (e.currentTarget as HTMLElement).style.color = '#94a3b8'; }}
      aria-label={`Notifications${unread > 0 ? ` (${unread} unread)` : ''}`}
    >
      <Bell className="w-5 h-5" />
      {unread > 0 && (
        <span
          className="absolute -top-0.5 -right-0.5 min-w-[16px] h-4 rounded-full flex items-center justify-center text-2xs font-bold text-white px-1"
          style={{ background: '#f97316', fontSize: '10px' }}
        >
          {unread > 9 ? '9+' : unread}
        </span>
      )}
    </button>
  );
};

export default NotificationBell;
