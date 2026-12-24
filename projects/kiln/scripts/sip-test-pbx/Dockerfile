FROM ubuntu:24.04
RUN apt-get update && DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends asterisk asterisk-core-sounds-en && rm -rf /var/lib/apt/lists/*
COPY pjsip.conf extensions.conf rtp.conf modules.conf /etc/asterisk/
COPY sounds/ /usr/share/asterisk/sounds/en/custom/
CMD ["asterisk", "-f", "-vvv"]
