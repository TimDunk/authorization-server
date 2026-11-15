

A self-signed certificate can encrypt HTTPS traffic, but Android and browsers do not automatically trust it.

For MediLog development, I recommend creating your own local Certificate Authority (CA), signing the Spring Authorization Server certificate with it, and installing the CA certificate on your physical Android device.

This is better than simply trusting a self-signed server certificate because you can use the same CA to sign certificates for other development services later.

## **1. Create a local CA**

Run these commands using OpenSSL on Windows (assuming OpenSSL is installed).

Generate the CA private key:

```
openssl genrsa -out medilog-dev-ca.key 4096
```

Generate the CA certificate:
 
```
MSYS_NO_PATHCONV=1 openssl req -x509 -new -nodes \
  -key medilog-dev-ca.key \
  -sha256 -days 3650 \
  -out medilog-dev-ca.crt \
  -subj "/C=IE/CN=MediLog"
```

MSYS_NO_PATHCONV=1 is required when perform the command from Git Bash on Windows

You now have:

- `medilog-dev-ca.key`: private CA key. Keep this secret.
- `medilog-dev-ca.crt`: public CA certificate. This is what you install on Android.

## **2. Generate the authorization server certificate**

Generate its private key:

```
openssl genrsa -out auth-server.key 2048
```

Create a certificate signing request:

```
MSYS_NO_PATHCONV=1 openssl req -new \
  -key auth-server.key \
  -out auth-server.csr \
  -subj "/CN=auth-server"
```

Create `auth-server.ext`:

```
authorityKeyIdentifier=keyid,issuer
basicConstraints=CA:FALSE
keyUsage=digitalSignature,keyEncipherment
extendedKeyUsage=serverAuth
subjectAltName=@alt_names

[alt_names]
DNS.1=auth-server
DNS.2=localhost
IP.1=127.0.0.1
IP.2=192.168.1.74
IP.3=192.168.137.30
```

Replace `192.168.1.74` with your computer's actual LAN IP.

Sign the certificate:

```
openssl x509 -req \
  -in auth-server.csr \
  -CA medilog-dev-ca.crt \
  -CAkey medilog-dev-ca.key \
  -CAcreateserial \
  -out auth-server.crt \
  -days 825 \
  -sha256 \
  -extfile auth-server.ext
```

## **3. Export the certificate and private key into PKCS12**

Spring Boot can use your existing PKCS12 configuration.

```
openssl pkcs12 -export \
  -in auth-server.crt \
  -inkey auth-server.key \
  -certfile medilog-dev-ca.crt \
  -name auth-server \
  -out auth-server.p12
```

Specify a password when prompted.

Put the resulting `auth-server.p12` in:

```
src/main/resources/auth-server.p12
```

Your Spring Boot configuration remains:

```
server:
  port: 9000
  ssl:
    enabled: true
    key-store: classpath:auth-server.p12
    key-store-password: your-password
    key-store-type: PKCS12
    key-alias: auth-server
```

## **4. Install the CA certificate on Android**

[Android Setup and Certificates](https://images.openai.com/static-rsc-4/p4XEKT2T7oOoW1i-78yGnwi2qN6AuidsP6SkxCD1mVetm4BfzsMAaYmBe7dAobfxuvH-Nm2wuHuYwdUxBk5tm-fJ-41JnOVDu1iYIKQDQ6b5fOuT9kaQ1VqW6VNHoQD2-RPu2JAlHBLGAtLQzPgpaZVVeLr2NCKbN9NZQHyf6NE?purpose=inline)

[help.totalav.com](https://help.totalav.com/en/tech/ab/-/android-setup-and-certificates?utm_source=chatgpt.com)

Transfer `medilog-dev-ca.crt` to your physical Android device.

Depending on your Android version, navigate to:

1. Settings
2. Security and privacy
3. More security settings
4. Encryption and credentials
5. Install a certificate
6. CA certificate

Select `medilog-dev-ca.crt`.

Android will warn you that installing a CA certificate allows it to inspect encrypted traffic. This is expected for your own development CA.

**Never install your CA private key (**`medilog-dev-ca.key`**) on the phone.**

## **5. Configure Android AppAuth**

One more important detail: Android applications targeting modern Android versions do not necessarily trust user-installed CA certificates by default.

For your development build, create:

`res/xml/network_security_config.xml`

```
<?xml version="1.0" encoding="utf-8"?>
<network-security-config>
    <base-config>
        <trust-anchors>
            <certificates src="system" />
            <certificates src="user" />
        </trust-anchors>
    </base-config>
</network-security-config>
```

Reference it in your development manifest:

```
<application
    android:networkSecurityConfig="@xml/network_security_config"
    ... >
</application>
```

This allows your development application to trust user-installed CAs while retaining normal system CA trust.

For production, do not ship this configuration unless you deliberately intend to trust user-installed CAs.

## **6. Verify everything**

Before returning to AppAuth, test:

```
curl --cacert medilog-dev-ca.crt https://192.168.1.74:9000/.well-known/openid-configuration
```

You should receive the discovery JSON without using `-k`.

Then verify:

- The issuer is `https://192.168.1.74:9000`.
- The certificate SAN contains `192.168.1.74`.
- Your Android device can reach that IP.
- Your development application trusts the installed CA.

## **One architectural recommendation**

For MediLog, I would keep separate configurations:

| Environment       | TLS                                      |
| ----------------- | ---------------------------------------- |
| Local development | Local development CA                     |
| Production        | Publicly trusted CA (e.g. Let's Encrypt) |

This keeps your OAuth2 architecture consistent without introducing development-only certificate workarounds into production.

**One security precaution:** Keep `medilog-dev-ca.key` outside your Git repository. Add it, along with `auth-server.key` and `auth-server.p12`, to `.gitignore`.