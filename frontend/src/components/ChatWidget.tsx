import { useEffect, useState } from "react";
import { Link } from "react-router";
import {
  type Conversation,
  getConversations,
  getMessages,
  type Message,
  sendMessage,
  subscribeMessages,
} from "../api/chat";
import { ME } from "../me";

export default function ChatWidget() {
  const [open, setOpen] = useState(false);
  const [conversations, setConversations] = useState<Conversation[]>([]);
  const [current, setCurrent] = useState<Conversation>();
  const [messages, setMessages] = useState<Message[]>([]);
  const [text, setText] = useState("");

  useEffect(() => {
    getConversations(ME).then(setConversations);
  }, []);

  useEffect(() => {
    if (current) getMessages(current.id).then(setMessages);
  }, [current]);

  // new message: reload the list, and add it if that chat is open
  useEffect(() => {
    return subscribeMessages(ME, (m) => {
      getConversations(ME).then(setConversations);
      if (m.conversationId === current?.id) setMessages((old) => [...old, m]);
    });
  }, [current]);

  if (!open) {
    return (
      <button
        className="fixed right-6 bottom-6 rounded bg-blue-300 px-4 py-2"
        onClick={() => setOpen(true)}
      >
        Messages
      </button>
    );
  }

  return (
    <div className="fixed right-6 bottom-6 w-80 rounded border bg-white p-2">
      <button onClick={() => setOpen(false)}>Close</button>

      {!current &&
        conversations.map((c) => (
          <button
            key={c.id}
            className="block w-full border-b p-2 text-left"
            onClick={() => setCurrent(c)}
          >
            {c.listing.title}: {c.lastMessage?.body}
          </button>
        ))}

      {current && (
        <div>
          <button onClick={() => setCurrent(undefined)}>Back</button>
          <Link
            to={`/listings/${current.listing.id}`}
            className="block font-bold"
          >
            {current.listing.title}
          </Link>
          <div className="max-h-80 overflow-y-auto">
            {messages.map((m) => (
              <p key={m.id} className={m.senderId === ME ? "text-right" : ""}>
                {m.body}
              </p>
            ))}
          </div>
          <form
            onSubmit={(e) => {
              e.preventDefault();
              if (text) sendMessage(current.id, ME, text);
              setText("");
            }}
          >
            <input
              className="border"
              value={text}
              onChange={(e) => setText(e.target.value)}
            />
            <button>Send</button>
          </form>
        </div>
      )}
    </div>
  );
}
