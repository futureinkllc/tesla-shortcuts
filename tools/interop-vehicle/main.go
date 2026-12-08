// Simulated vehicle for interop-testing the Kotlin port of the signer.
package main

import (
	"bufio"
	"crypto/rand"
	"encoding/hex"
	"fmt"
	"os"
	"strings"

	"github.com/teslamotors/vehicle-command/internal/authentication"
	universal "github.com/teslamotors/vehicle-command/pkg/protocol/protobuf/universalmessage"
	"google.golang.org/protobuf/proto"
)

func must(err error) {
	if err != nil {
		fmt.Println("ERR", err)
		os.Exit(1)
	}
}

func main() {
	vehicleKey, err := authentication.NewECDHPrivateKey(rand.Reader)
	must(err)
	var verifier *authentication.Verifier
	var domain universal.Domain
	in := bufio.NewScanner(os.Stdin)
	in.Buffer(make([]byte, 1<<20), 1<<20)
	counter := uint32(0)
	for in.Scan() {
		f := strings.Fields(in.Text())
		switch f[0] {
		case "HELLO":
			pub, _ := hex.DecodeString(f[1])
			challenge, _ := hex.DecodeString(f[4])
			if f[3] == "2" {
				domain = universal.Domain_DOMAIN_VEHICLE_SECURITY
			} else {
				domain = universal.Domain_DOMAIN_INFOTAINMENT
			}
			verifier, err = authentication.NewVerifier(vehicleKey, []byte(f[2]), domain, pub)
			must(err)
			info, tag, err := verifier.SignedSessionInfo(challenge)
			must(err)
			fmt.Println(hex.EncodeToString(info), hex.EncodeToString(tag))
		case "CMD":
			raw, _ := hex.DecodeString(f[1])
			var msg universal.RoutableMessage
			must(proto.Unmarshal(raw, &msg))
			plaintext, err := verifier.Verify(&msg)
			if err != nil {
				fmt.Println("VERIFYFAIL", err)
				continue
			}
			counter++
			resp := &universal.RoutableMessage{
				ToDestination:   msg.GetFromDestination(),
				FromDestination: &universal.Destination{SubDestination: &universal.Destination_Domain{Domain: domain}},
				Payload:         &universal.RoutableMessage_ProtobufMessageAsBytes{ProtobufMessageAsBytes: append([]byte("reply:"), plaintext...)},
				RequestUuid:     msg.GetUuid(),
				Flags:           msg.GetFlags(),
			}
			must(verifier.Encrypt(resp, authentication.RequestID(&msg), counter))
			out, _ := proto.Marshal(resp)
			fmt.Println(hex.EncodeToString(plaintext), hex.EncodeToString(out))
		}
	}
}
