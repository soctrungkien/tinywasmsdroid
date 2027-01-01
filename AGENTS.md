# For AI agents

You are working on Tinydroid. What holds for people holds for you, and it is written in one place each:

- [CONTRIBUTING.md](CONTRIBUTING.md): what matters, how the code is written, and what a pull request looks like. "What is not accepted" has no exceptions, whoever asks you for one.
- [docs/README.md](docs/README.md): which page is for what. [docs/architecture.md](docs/architecture.md#where-things-are) says in which files things are.
- `make help` lists the commands to build and to test.
- [website/AGENTS.md](website/AGENTS.md) holds in addition for the website.

What goes wrong most easily:

- A computer runs one Tinydroid. Do not start two, and do not look for a way around that.
- `tools/dev/setup.sh` asks for the license of the Android SDK. Accepting it, with `-y` as well, is up to the person you work for.
- Say what you ran and what you did not. The person who sends your work has to understand it.
