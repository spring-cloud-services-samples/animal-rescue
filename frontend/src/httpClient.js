import axios from 'axios';

const backendBaseUrl = import.meta.env.VITE_BACKEND_BASE_URI || '';
const chatServerUrl = import.meta.env.VITE_CHAT_SERVER_URI || '/chat';

// size is optional: without it the backend uses its configured page size (animals.page-size)
export async function getAnimals(page = 0, size) {
    return axios
        .get(`${backendBaseUrl}/animals`, {
            params: { page, ...(size !== undefined && { size }) },
            headers: { 'API-Version': '2.0' },
        })
        .then(res => res.data);
}

export async function submitAdoptionRequest({animalId, email, notes}) {
    return axios.post(`${backendBaseUrl}/animals/${animalId}/adoption-requests`, {email, notes});
}

export async function editAdoptionRequest({animalId, adoptionRequestId, email, notes}) {
    return axios.put(`${backendBaseUrl}/animals/${animalId}/adoption-requests/${adoptionRequestId}`,
        {email, notes});
}

export async function deleteAdoptionRequest({animalId, adoptionRequestId}) {
    return axios.delete(`${backendBaseUrl}/animals/${animalId}/adoption-requests/${adoptionRequestId}`);
}

export function sendChatMessage({message, history, username}) {
    const headers = {'Content-Type': 'application/json'};
    if (username) {
        headers['X-Authenticated'] = 'true';
    }
    return fetch(`${chatServerUrl}`, {
        method: 'POST',
        headers,
        credentials: 'include',
        body: JSON.stringify({message, history}),
    });
}

export async function getUsername() {
    return axios
        .get(`${backendBaseUrl}/whoami`, { transformResponse: [data  => data] } ) // Transform data to string. Google auth username is in form of bigint so frontend may have trouble handling it without this transformation.
        .then(res => {
            if (res.request.responseURL && !res.request.responseURL.endsWith('whoami')) {
                return '';
            }
            return res.data;
        })
        .catch(err => {
            console.error('Failed to fetched username', err);
            return '';
        });
}

// Who the signed-in user is and whether they work for the animal rescue (employees see AI assessments of adopters).
// Not signed in, or the call fails: a potential adopter.
export async function getMe() {
    return axios
        .get(`${backendBaseUrl}/me`)
        .then(res => ({username: res.data.username, employee: res.data.employee === true}))
        .catch(() => ({username: '', employee: false}));
}

// Feature flags (Application Configuration). If they cannot be fetched, everything stays enabled.
export async function getFeatures() {
    return axios
        .get(`${backendBaseUrl}/features`)
        .then(res => res.data)
        .catch(() => ({chatEnabled: true}));
}
