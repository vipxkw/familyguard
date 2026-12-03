package store

import (
	"encoding/json"

	"familyguard/server/internal/model"
)

func encodePolicy(p model.Policy) (string, error) {
	b, err := json.Marshal(p)
	if err != nil {
		return "", err
	}
	return string(b), nil
}

func decodePolicy(body string) (model.Policy, error) {
	var p model.Policy
	if err := json.Unmarshal([]byte(body), &p); err != nil {
		return model.DefaultPolicy(), err
	}
	if p.Questions == nil {
		p.Questions = []model.QuizQuestion{}
	}
	if p.Rules == nil {
		p.Rules = []model.AppRule{}
	}
	if p.BlockedPackages == nil {
		p.BlockedPackages = []string{}
	}
	return p, nil
}
