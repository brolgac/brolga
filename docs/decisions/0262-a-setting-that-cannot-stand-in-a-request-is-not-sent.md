# 0262: A setting that can't stand in a request is not sent

- Status: adopted
- Date: 2026-12-28
- Issue: #1024

## Decision

The HTTP clients put two system properties into the head of a request: `http.agent` and `java.version` become its `User-Agent` field. A SOCKS version 4 connection sends a third one, `user.name`, as the user's name.

A program can set these properties to any text. When the text can't stand in that place, the connection or request fails and nothing of the request is sent:

- `http.agent` or `java.version` holds a control character other than a tab, such as a line break. RFC 9110, section 5.5, doesn't allow these characters in a field.
- `user.name` holds a NUL character. In SOCKS version 4 a NUL ends the name, so the rest would be read as something else.

`user.name` stays the user's name for SOCKS version 4. Sending an empty name was considered (#1105), so that a program doesn't tell a proxy who runs it. The owner decided against it on 2026-12-29 for three reasons:

- Java has no other way for a program to give this name for a connection.
- It only concerns SOCKS version 4, which is old. Version 5 asks for a login with the program's own `Authenticator`.
- OpenJDK sends the same name.

A request that sets its own `User-Agent` isn't affected, except when it goes through a proxy's tunnel, because the tunnel's `CONNECT` request uses the two properties.

## Evidence

`a_setting_with_a_control_character_is_not_sent` sets each property and looks at what the server or proxy received. It covers `URL` connections, `HttpClient`, tunnels and SOCKS version 4. It fails when any one of the checks is taken out.

## What is given up

A program with such a text in one of these properties gets an exception instead of an answer. The clients don't drop the characters or fall back to another name, because the server would then see a name that the program didn't choose.

## What would reopen it

A real program that depends on such a value.
