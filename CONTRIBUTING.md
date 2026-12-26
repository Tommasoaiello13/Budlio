# Contributing

- **Report a problem:** say which phone, Android version and earbuds you use, what you did and what happened, and paste
  the connection log (at the bottom of the app). Read it first: it tells when you wore the earbuds, spoke or pressed.
- **Report that it works:** a message with your phone, your earbuds and the list of settings you see helps to extend the
  list of models.
- **Change the code:** keep one purpose per change. `python build.py android-tools ..\budlio-key` must finish (a compiler warning stops it), and a change
  to a message needs a check in [`test/AapTest.java`](test/AapTest.java).

Three rules keep the app what it is: no new permission without a strong reason, no network, and no message to the
earbuds whose meaning is not known from a source you can name.

By contributing you agree that your work is published under the licence of this project ([LICENSE](LICENSE), with the
terms in [NOTICE](NOTICE)).
